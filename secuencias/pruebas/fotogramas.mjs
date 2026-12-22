// Dibujos neutros de cualquier medida, solo para probar. No son el arte de ninguna app.
import { crc32, deflateSync } from "node:zlib";

const trozo = (tipo, d) => {
  const b = Buffer.alloc(12 + d.length);
  b.writeUInt32BE(d.length, 0); b.write(tipo, 4, "latin1"); d.copy(b, 8);
  b.writeUInt32BE(crc32(b.subarray(4, 8 + d.length)), 8 + d.length);
  return b;
};

/** `gris(x, y)` da el tono de cada píxel, de 0 a 255. */
export function png(ancho, alto, gris) {
  const d = Buffer.alloc((ancho + 1) * alto), h = Buffer.alloc(13);
  for (let y = 0; y < alto; y++) for (let x = 0; x < ancho; x++) d[y * (ancho + 1) + 1 + x] = gris(x, y);
  h.writeUInt32BE(ancho, 0); h.writeUInt32BE(alto, 4); h[8] = 8;
  return Buffer.concat([Buffer.from("89504e470d0a1a0a", "hex"), trozo("IHDR", h), trozo("IDAT", deflateSync(d)), trozo("IEND", Buffer.alloc(0))]);
}

/** Una pelota que rebota sobre un suelo que corre. La última empalma con la primera. */
export function pelota(ancho, alto, total) {
  const r = Math.max(3, Math.round(alto / 9)), suelo = alto - Math.max(4, Math.round(alto / 6));
  return Array.from({ length: total }, (_, n) => {
    const f = n / total, cx = ancho / 2, cy = suelo - r - Math.abs(Math.sin(f * Math.PI * 4)) * (suelo - 2 * r - 3);
    const corre = Math.round(f * 40);
    return png(ancho, alto, (x, y) => {
      const lejos = Math.hypot(x - cx + .5, y - cy + .5);
      if (lejos < r) return lejos < r - 1.6 ? 255 : 40;
      if (y >= suelo) return y === suelo + 2 && (x + corre) % 20 < 9 ? 150 : 90;
      return y > suelo - 5 - 3 * Math.sin((x + corre) * Math.PI / 20) ? 165 : 205;
    });
  });
}
