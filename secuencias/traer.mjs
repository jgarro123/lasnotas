// Mete en la biblioteca una animación recién dibujada, aunque venga ampliada y con márgenes.
//
//   node secuencias/traer.mjs <nombre> <imagen 1> <imagen 2> … [--fija] [--reemplazar]
//
// Las imágenes van en el orden en que se ven. Las reduce a su tamaño original, quita los márgenes, iguala la
// altura del suelo o del agua y se salta las vacías. El dibujo no se toca. Los originales tampoco.
// Con --fija todas quedan en su sitio y no se salta ninguna: para las que ya vienen alineadas, como un video.
import { existsSync, mkdirSync, readFileSync, readdirSync, rmSync, writeFileSync } from "node:fs";
import path from "node:path";
import { fileURLToPath, pathToFileURL } from "node:url";
import { escribirPng, pixeles } from "./png.mjs";

const mcd = (a, b) => b ? mcd(b, a % b) : a;

/** Cuánto está ampliada y dónde empieza la cuadrícula, mirando dónde cambia el color. */
export function cuadricula({ ancho, alto, px }) {
  const xs = new Set(), ys = new Set();
  for (let y = 0; y < alto; y++) for (let x = 0; x < ancho; x++) {
    const v = px[y * ancho + x];
    if (x && v !== px[y * ancho + x - 1]) xs.add(x);
    if (y && v !== px[(y - 1) * ancho + x]) ys.add(y);
  }
  const paso = s => { const [p, ...r] = s; return r.reduce((g, v) => mcd(g, Math.abs(v - p)), 0); };
  const lado = mcd(paso(xs), paso(ys)) || 1;
  return { lado, x: [...xs][0] % lado || 0, y: [...ys][0] % lado || 0 };
}

export function ajustar(imagenes, { fija = false } = {}) {
  const llenas = imagenes.filter(i => i.px.some(Boolean));
  if (!llenas.length) throw new Error("Todas las imágenes están vacías.");
  const rejas = llenas.map(cuadricula), lado = rejas.map(r => r.lado).reduce(mcd);
  // Fija: la cuadrícula empieza en el mismo sitio en todas y las vacías conservan su turno.
  const reja = rejas[0];
  if (fija && rejas.some(r => (r.x - reja.x) % lado || (r.y - reja.y) % lado)) throw new Error("Con --fija todas deben tener la misma cuadrícula.");
  const chicas = (fija ? imagenes : llenas).map((im, n) => {
    const { x: rx, y: ry } = fija ? reja : rejas[n];
    const ox = rx % lado, oy = ry % lado, dx = ox ? 1 : 0, dy = oy ? 1 : 0;
    const ancho = Math.ceil((im.ancho - ox) / lado) + dx, alto = Math.ceil((im.alto - oy) / lado) + dy, px = new Uint32Array(ancho * alto);
    for (let y = 0; y < alto; y++) for (let x = 0; x < ancho; x++) {
      px[y * ancho + x] = im.px[Math.max(0, oy + (y - dy) * lado) * im.ancho + Math.max(0, ox + (x - dx) * lado)];
    }
    const filas = Array.from({ length: alto }, (_, y) => px.subarray(y * ancho, (y + 1) * ancho).reduce((t, v) => t + !!v, 0));
    // El suelo es la fila más baja con bastante dibujo: unas gotas sueltas por debajo no cuentan.
    const suelo = fija ? 0 : filas.findLastIndex(f => f >= Math.max(...filas) * .3);
    let x0 = ancho, x1 = 0;
    px.forEach((v, i) => { if (v) { x0 = Math.min(x0, i % ancho); x1 = Math.max(x1, i % ancho); } });
    return { ancho, alto, px, suelo, x0, x1, y0: filas.findIndex(Boolean), y1: filas.findLastIndex(Boolean) };
  }), conDibujo = chicas.filter(c => c.y0 >= 0);
  const x0 = Math.min(...conDibujo.map(c => c.x0)), W = Math.max(...conDibujo.map(c => c.x1)) - x0 + 1;
  const sube = Math.max(...conDibujo.map(c => c.suelo - c.y0)), H = sube + Math.max(...conDibujo.map(c => c.y1 - c.suelo)) + 1;
  const listas = chicas.map(c => {
    const o = new Uint32Array(W * H);
    c.px.forEach((v, i) => { if (v) o[(Math.floor(i / c.ancho) - c.suelo + sube) * W + i % c.ancho - x0] = v; });
    return { ancho: W, alto: H, px: o };
  });
  return { lado, vacias: imagenes.length - llenas.length, listas };
}

if (process.argv[1] && import.meta.url === pathToFileURL(process.argv[1]).href) {
  const a = process.argv.slice(2), reemplazar = a.includes("--reemplazar"), fija = a.includes("--fija"), [nombre, ...rutas] = a.filter(x => !x.startsWith("--"));
  if (!/^[a-z0-9-]+$/.test(nombre ?? "") || !rutas.length) {
    console.error("Uso: node secuencias/traer.mjs <nombre> <imagen 1> <imagen 2> … [--fija] [--reemplazar]");
    process.exit(2);
  }
  const d = path.join(path.dirname(fileURLToPath(import.meta.url)), "biblioteca", nombre), ficha = path.join(d, "animacion.json");
  if (existsSync(d) && !reemplazar) { console.error(`«${nombre}» ya está en la biblioteca. Usa otro nombre o --reemplazar.`); process.exit(1); }
  const r = ajustar(rutas.map(x => pixeles(readFileSync(x))), { fija }), { ancho, alto } = r.listas[0];
  mkdirSync(d, { recursive: true });
  readdirSync(d).filter(n => /^\d+\.png$/.test(n)).forEach(n => rmSync(path.join(d, n)));
  r.listas.forEach((x, i) => writeFileSync(path.join(d, `${i + 1}.png`), escribirPng(x)));
  if (!existsSync(ficha)) writeFileSync(ficha, JSON.stringify({ titulo: nombre, origen: "", porSegundo: 10, quieta: 1 }, null, 2) + "\n");
  console.log(`${nombre}: ${r.listas.length} imágenes de ${ancho} × ${alto} (venían ampliadas ${r.lado} veces; ${r.vacias} vacías${fija ? ", en su sitio" : " quitadas"}). Completa ${path.relative(".", ficha)}.`);
}
