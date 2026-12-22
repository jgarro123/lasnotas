// Revisa una carpeta de PNG numerados y la deja lista para una app.
//
//   node secuencias/preparar.mjs <carpeta con los PNG> <destino> [--fps 12] [--una-vez] [--quieta 1] [--medida 400x80]
//
//   Las notas:  destino = app/src/main/assets/secuencias/<nombre>
//   MI lector:  destino = app/public/secuencias/<nombre>
//
// No cambia los originales. Si algo está mal lo dice todo junto y no toca el destino.
import { crc32, inflateSync } from "node:zlib";
import { existsSync, mkdirSync, readFileSync, readdirSync, renameSync, rmSync, statSync, writeFileSync } from "node:fs";
import path from "node:path";
import { pathToFileURL } from "node:url";

const CANALES = { 0: 1, 2: 3, 3: 1, 4: 2, 6: 4 };

/** Medida y dibujo de un PNG. Falla si está cortado o dañado. */
export function leerPng(b) {
  if (b.length < 8 || b.readUInt32BE(0) !== 0x89504e47 || b.readUInt32BE(4) !== 0x0d0a1a0a) throw new Error("no es un PNG de verdad");
  let cabeza, fin = false;
  const datos = [];
  for (let i = 8; i + 12 <= b.length && !fin;) {
    const largo = b.readUInt32BE(i), tipo = b.toString("latin1", i + 4, i + 8), hasta = i + 8 + largo;
    if (hasta + 4 > b.length || crc32(b.subarray(i + 4, hasta)) !== b.readUInt32BE(hasta)) throw new Error("está dañado");
    const d = b.subarray(i + 8, hasta);
    if (tipo === "IHDR") cabeza = { ancho: d.readUInt32BE(0), alto: d.readUInt32BE(4), bits: d[8], color: d[9], entrelazado: d[12] };
    else if (tipo === "acTL") throw new Error("es un PNG animado: hay que separarlo en imágenes");
    else if (tipo === "IDAT") datos.push(d);
    else if (tipo === "IEND") fin = true;
    i = hasta + 4;
  }
  if (!cabeza || !fin) throw new Error("está cortado");
  let dibujo;
  try { dibujo = inflateSync(Buffer.concat(datos), { maxOutputLength: 64 << 20 }); } catch { throw new Error("está dañado"); }
  const { ancho, alto, bits, color, entrelazado } = cabeza;
  if (!entrelazado && dibujo.length !== alto * (1 + Math.ceil(ancho * bits * CANALES[color] / 8))) throw new Error("está dañado");
  return { ancho, alto, dibujo };
}

/** Todo lo que hay que arreglar, lo que conviene mirar y la ficha si está bien. */
export function revisar(archivos, { fps = 12, bucle = true, quieto = 1, medida } = {}) {
  const errores = [], avisos = [], lista = [];
  for (const { nombre, datos } of archivos) {
    const numero = nombre.match(/(\d+)\D*\.png$/i)?.[1];
    if (numero === undefined) { errores.push(`«${nombre}» no tiene número.`); continue; }
    try { lista.push({ nombre, datos, numero: +numero, ...leerPng(datos) }); } catch (e) { errores.push(`«${nombre}» ${e.message}.`); }
  }
  lista.sort((a, b) => a.numero - b.numero);
  if (!archivos.length) errores.push("No hay ningún PNG en la carpeta.");
  if (!Number.isInteger(fps) || fps < 1 || fps > 30) errores.push("La velocidad va de 1 a 30 imágenes por segundo.");
  if (!errores.length && lista.length > 2000) errores.push(`Son ${lista.length} imágenes: el máximo es 2000.`);
  if (lista.length && !errores.length) {
    const [p] = lista, [w, h] = medida ?? [p.ancho, p.alto];
    for (let i = 1; i < lista.length; i++) {
      const a = lista[i - 1].numero, b = lista[i].numero;
      if (a === b) errores.push(`El número ${b} está repetido.`);
      else if (b !== a + 1) errores.push(b === a + 2 ? `Falta la imagen ${a + 1}.` : `Faltan las imágenes de la ${a + 1} a la ${b - 1}.`);
    }
    for (const x of lista) if (x.ancho !== w || x.alto !== h) errores.push(`«${x.nombre}» mide ${x.ancho} × ${x.alto} y debe medir ${w} × ${h}.`);
    if (w * h > 1e6) errores.push(`${w} × ${h} es demasiado grande para pixel art: guárdala en su tamaño original.`);
    else if (w > 640 || h > 640) avisos.push(`${w} × ${h} es grande para pixel art. ¿Está ampliada? Conviene el tamaño original.`);
    if (!Number.isInteger(quieto) || quieto < 1 || quieto > lista.length) errores.push(`La imagen quieta debe ser de la 1 a la ${lista.length}.`);
    if (bucle && lista.length > 1 && lista.at(-1).dibujo.equals(p.dibujo)) avisos.push("La última imagen es igual a la primera: al repetirse se verá una pausa. Quita la última.");
    const peso = lista.reduce((t, x) => t + x.datos.length, 0);
    if (peso > 5e6) avisos.push(`Pesa ${(peso / 1e6).toFixed(1)} MB, y eso se suma a la app.`);
  }
  const ficha = errores.length ? null
    : { ancho: lista[0].ancho, alto: lista[0].alto, fotogramas: lista.length, porSegundo: fps, bucle, quieto };
  return { errores, avisos, ficha, lista };
}

export function preparar(origen, destino, opciones) {
  const archivos = readdirSync(origen).filter(n => /\.png$/i.test(n)).map(nombre => ({ nombre, datos: readFileSync(path.join(origen, nombre)) }));
  const r = revisar(archivos, opciones);
  if (!r.ficha) return r;
  if (existsSync(destino)) {
    // Solo se reemplaza lo que hizo este mismo programa.
    const ajenos = statSync(destino).isDirectory() ? readdirSync(destino).filter(n => n !== "secuencia.json" && !/^\d{4}\.png$/.test(n)) : [destino];
    if (ajenos.length || path.resolve(origen) === path.resolve(destino)) {
      return { ...r, ficha: null, errores: [`En el destino hay cosas que no son de una animación preparada (${ajenos[0] ?? "los originales"}). No se tocó nada.`] };
    }
  }
  const nueva = `${destino}.nueva`;
  rmSync(nueva, { recursive: true, force: true });
  mkdirSync(nueva, { recursive: true });
  r.lista.forEach((x, i) => writeFileSync(path.join(nueva, `${String(i + 1).padStart(4, "0")}.png`), x.datos));
  writeFileSync(path.join(nueva, "secuencia.json"), JSON.stringify(r.ficha) + "\n");
  rmSync(destino, { recursive: true, force: true });
  renameSync(nueva, destino);
  return r;
}

if (process.argv[1] && import.meta.url === pathToFileURL(process.argv[1]).href) {
  const a = process.argv.slice(2), rutas = [], op = {};
  for (let i = 0; i < a.length; i++) {
    if (a[i] === "--fps") op.fps = Number(a[++i]);
    else if (a[i] === "--una-vez") op.bucle = false;
    else if (a[i] === "--quieta") op.quieto = Number(a[++i]);
    else if (a[i] === "--medida") op.medida = a[++i].split("x").map(Number);
    else rutas.push(a[i]);
  }
  if (rutas.length !== 2 || !existsSync(rutas[0])) {
    console.error("Uso: node secuencias/preparar.mjs <carpeta con los PNG> <destino> [--fps 12] [--una-vez] [--quieta 1] [--medida 400x80]");
    process.exit(2);
  }
  const { errores, avisos, ficha } = preparar(...rutas, op);
  avisos.forEach(x => console.log(`Ojo: ${x}`));
  if (!ficha) {
    console.error(`Hay que arreglar ${errores.length}:\n${errores.map(x => `  - ${x}`).join("\n")}`);
    process.exit(1);
  }
  console.log(`Lista: ${ficha.fotogramas} imágenes de ${ficha.ancho} × ${ficha.alto}, ${(ficha.fotogramas / ficha.porSegundo).toFixed(1)} segundos${ficha.bucle ? ", en bucle" : ", una vez"}.`);
}
