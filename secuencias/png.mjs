// Leer y escribir PNG píxel a píxel, sin dependencias.
import { crc32, deflateSync, inflateSync } from "node:zlib";

const CANALES = { 0: 1, 2: 3, 3: 1, 4: 2, 6: 4 };

/** Medida y dibujo de un PNG. Falla si está cortado o dañado. */
export function leerPng(b) {
  if (b.length < 8 || b.readUInt32BE(0) !== 0x89504e47 || b.readUInt32BE(4) !== 0x0d0a1a0a) throw new Error("no es un PNG de verdad");
  let cabeza, paleta, alfas, fin = false;
  const datos = [];
  for (let i = 8; i + 12 <= b.length && !fin;) {
    const largo = b.readUInt32BE(i), tipo = b.toString("latin1", i + 4, i + 8), hasta = i + 8 + largo;
    if (hasta + 4 > b.length || crc32(b.subarray(i + 4, hasta)) !== b.readUInt32BE(hasta)) throw new Error("está dañado");
    const d = b.subarray(i + 8, hasta);
    if (tipo === "IHDR") cabeza = { ancho: d.readUInt32BE(0), alto: d.readUInt32BE(4), bits: d[8], color: d[9], entrelazado: d[12] };
    else if (tipo === "acTL") throw new Error("es un PNG animado: hay que separarlo en imágenes");
    else if (tipo === "PLTE") paleta = d;
    else if (tipo === "tRNS") alfas = d;
    else if (tipo === "IDAT") datos.push(d);
    else if (tipo === "IEND") fin = true;
    i = hasta + 4;
  }
  if (!cabeza || !fin) throw new Error("está cortado");
  let dibujo;
  try { dibujo = inflateSync(Buffer.concat(datos), { maxOutputLength: 64 << 20 }); } catch { throw new Error("está dañado"); }
  const { ancho, alto, bits, color, entrelazado } = cabeza;
  if (!entrelazado && dibujo.length !== alto * (1 + Math.ceil(ancho * bits * CANALES[color] / 8))) throw new Error("está dañado");
  return { ...cabeza, dibujo, paleta, alfas };
}

/** { ancho, alto, px }: un entero RGBA por píxel; 0 es transparente. */
export function pixeles(datos) {
  const { ancho, alto, bits, color, entrelazado, dibujo: d, paleta, alfas } = leerPng(datos);
  const indices = color === 3 && paleta;
  if ((bits !== 8 && !indices) || (color !== 6 && color !== 2 && !indices) || entrelazado) throw new Error("debe ser un PNG normal, a todo color o con paleta");
  const c = CANALES[color], fila = Math.ceil(ancho * bits * c / 8), px = new Uint32Array(ancho * alto);
  let antes = new Uint8Array(fila);
  for (let y = 0, i = 0; y < alto; y++) {
    const filtro = d[i++], f = new Uint8Array(fila);
    for (let x = 0; x < fila; x++) {
      const a = x < c ? 0 : f[x - c], b = antes[x], e = x < c ? 0 : antes[x - c];
      let suma = 0;
      if (filtro === 1) suma = a;
      else if (filtro === 2) suma = b;
      else if (filtro === 3) suma = (a + b) >> 1;
      else if (filtro === 4) {
        const p = a + b - e, pa = Math.abs(p - a), pb = Math.abs(p - b), pe = Math.abs(p - e);
        suma = pa <= pb && pa <= pe ? a : pb <= pe ? b : e;
      }
      f[x] = d[i++] + suma;
    }
    if (indices) for (let x = 0; x < ancho; x++) {
      const n = f[x * bits >> 3] >> 8 - bits - x * bits % 8 & (1 << bits) - 1, alfa = alfas?.[n] ?? 255;
      if (n * 3 >= paleta.length) throw new Error("está dañado");
      px[y * ancho + x] = alfa ? (paleta[n * 3] << 24 | paleta[n * 3 + 1] << 16 | paleta[n * 3 + 2] << 8 | alfa) >>> 0 : 0;
    } else for (let x = 0; x < ancho; x++) {
      const k = x * c, alfa = c === 4 ? f[k + 3] : 255;
      px[y * ancho + x] = alfa ? (f[k] << 24 | f[k + 1] << 16 | f[k + 2] << 8 | alfa) >>> 0 : 0;
    }
    antes = f;
  }
  return { ancho, alto, px };
}

const trozo = (tipo, d) => {
  const b = Buffer.alloc(12 + d.length);
  b.writeUInt32BE(d.length, 0); b.write(tipo, 4, "latin1"); d.copy(b, 8);
  b.writeUInt32BE(crc32(b.subarray(4, 8 + d.length)), 8 + d.length);
  return b;
};

/** Con paleta si le bastan 256 colores: los píxeles son los mismos y pesa mucho menos. */
export function escribirPng({ ancho, alto, px }) {
  const colores = [...new Set(px)].sort((a, b) => a - b), h = Buffer.alloc(13);
  h.writeUInt32BE(ancho, 0); h.writeUInt32BE(alto, 4); h[8] = 8;
  let d, tabla = [];
  if (colores.length <= 256) {
    const cual = new Map(colores.map((v, i) => [v, i]));
    d = Buffer.alloc((ancho + 1) * alto); h[9] = 3;
    for (let y = 0; y < alto; y++) for (let x = 0; x < ancho; x++) d[y * (ancho + 1) + 1 + x] = cual.get(px[y * ancho + x]);
    tabla = [trozo("PLTE", Buffer.from(colores.flatMap(v => [v >>> 24, v >>> 16 & 255, v >>> 8 & 255])))];
    if (colores.some(v => (v & 255) < 255)) tabla.push(trozo("tRNS", Buffer.from(colores.map(v => v & 255))));
  } else {
    d = Buffer.alloc((ancho * 4 + 1) * alto); h[9] = 6;
    for (let y = 0; y < alto; y++) for (let x = 0; x < ancho; x++) d.writeUInt32BE(px[y * ancho + x], y * (ancho * 4 + 1) + 1 + x * 4);
  }
  return Buffer.concat([Buffer.from("89504e470d0a1a0a", "hex"), trozo("IHDR", h), ...tabla, trozo("IDAT", deflateSync(d, { level: 9 })), trozo("IEND", Buffer.alloc(0))]);
}

/** Un lienzo de otra medida con el dibujo puesto en (dx, dy); lo que no cabe se pierde. */
export function poner({ ancho, alto, px }, W, H, dx, dy, fondo = 0) {
  const o = new Uint32Array(W * H).fill(fondo);
  for (let y = 0; y < alto; y++) for (let x = 0; x < ancho; x++) {
    const v = px[y * ancho + x], X = x + dx, Y = y + dy;
    if (v && X >= 0 && X < W && Y >= 0 && Y < H) o[Y * W + X] = v;
  }
  return { ancho: W, alto: H, px: o };
}
