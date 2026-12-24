// Pone en una app las animaciones de la biblioteca, y rehace la página para verlas todas.
//
//   node secuencias/montar.mjs [secuencias/apps/las-notas.json]
import { existsSync, mkdirSync, mkdtempSync, readFileSync, readdirSync, rmSync, writeFileSync } from "node:fs";
import { tmpdir } from "node:os";
import path from "node:path";
import { fileURLToPath, pathToFileURL } from "node:url";
import { escribirPng, pixeles, poner } from "./png.mjs";
import { preparar } from "./preparar.mjs";

const AQUI = path.dirname(fileURLToPath(import.meta.url)), RAIZ = path.dirname(AQUI);
const json = r => JSON.parse(readFileSync(r, "utf8"));

export function animacion(nombre) {
  const d = path.join(AQUI, "biblioteca", nombre), n = readdirSync(d).filter(x => /^\d+\.png$/.test(x)).length;
  return { nombre, ...json(path.join(d, "animacion.json")), imagenes: Array.from({ length: n }, (_, i) => readFileSync(path.join(d, `${i + 1}.png`))) };
}

/**
 * Las imágenes de un sitio de la app, con su medida, fondo y descanso, y las opciones para preparar.mjs.
 * Con `turno`, la que no cabe en la medida se queda con la suya: la app la muestra completa dentro del sitio.
 */
export function paraSitio({ animacion: nombre, medida: [W, H], unaVez = false, descanso = 0, fondo, porSegundo, turno = false, lugar = .5 }) {
  if (!(lugar >= 0 && lugar <= 1)) throw new Error(`«${nombre}»: el lugar va de 0 (izquierda) a 1 (derecha).`);
  const a = animacion(nombre), fps = porSegundo ?? a.porSegundo, vacias = Math.round(descanso * fps);
  const color = fondo ? (parseInt(fondo.slice(1), 16) * 256 + 255) >>> 0 : 0;
  const dibujos = a.imagenes.map(pixeles), entera = turno && dibujos.some(p => p.ancho > W || p.alto > H);
  if (entera) [W, H] = [dibujos[0].ancho, dibujos[0].alto];
  const hechas = dibujos.map(p => {
    if (p.ancho > W || p.alto > H) throw new Error(`«${nombre}» mide ${p.ancho} × ${p.alto} y no cabe en ${W} × ${H}.`);
    return escribirPng(poner(p, W, H, Math.floor((W - p.ancho) * lugar), H - p.alto, color));
  });
  const vacia = escribirPng({ ancho: W, alto: H, px: new Uint32Array(W * H).fill(color) });
  // El descanso va delante: así, tras la entrada, no salta dos veces seguidas.
  return {
    entera,
    entrada: vacias + (a.entrada ?? 1),
    imagenes: [...Array(vacias).fill(vacia), ...hechas],
    opciones: { fps, bucle: !unaVez && !turno, quieto: unaVez ? vacias + hechas.length : vacias + a.quieta, medida: [W, H] },
  };
}

/**
 * Un sitio con `animacion` es una carpeta con su nombre. Con `animaciones` es una carpeta por cada una,
 * `<sitio>-<animación>`, y `<sitio>.json`, que dice cuáles se turnan.
 */
export function montar(app, destino = path.join(RAIZ, app.destino)) {
  const puestas = new Set();
  mkdirSync(destino, { recursive: true });
  const poner = (carpeta, s) => {
    const { imagenes, opciones, entera, entrada } = paraSitio(s), d = mkdtempSync(path.join(tmpdir(), "montar-"));
    try {
      imagenes.forEach((b, i) => writeFileSync(path.join(d, `${i + 1}.png`), b));
      const r = preparar(d, path.join(destino, carpeta), opciones);
      if (!r.ficha) throw new Error(r.errores.join(" "));
      console.log(`${carpeta}: ${s.animacion}, ${r.ficha.fotogramas} imágenes, ${(r.ficha.fotogramas / r.ficha.porSegundo).toFixed(1)} segundos.`);
    } finally { rmSync(d, { recursive: true, force: true }); }
    puestas.add(carpeta);
    return { carpeta, ...entera && { entera, ...s.lugar !== undefined && { lugar: s.lugar } }, entrada };
  };
  for (const [sitio, s] of Object.entries(app.sitios)) {
    const lista = path.join(destino, `${sitio}.json`);
    if (!s.animaciones) { poner(sitio, s); rmSync(lista, { force: true }); continue; }
    const [ancho, alto] = s.medida, animaciones = s.animaciones.map(a => typeof a === "string" ? { animacion: a } : a)
      .map(a => poner(`${sitio}-${a.animacion}`, { ...s, ...a, turno: true }));
    writeFileSync(lista, JSON.stringify({ ancho, alto, animaciones }) + "\n");
  }
  // Las que ya no se usan en estos sitios se van: si no, seguirían pesando en la app.
  for (const n of readdirSync(destino)) {
    if (!puestas.has(n) && Object.keys(app.sitios).some(s => n === s || n.startsWith(`${s}-`)) && existsSync(path.join(destino, n, "secuencia.json"))) {
      rmSync(path.join(destino, n), { recursive: true });
    }
  }
}

function pagina() {
  const todas = readdirSync(path.join(AQUI, "biblioteca")).sort().map(animacion).map(a => {
    const { ancho, alto } = pixeles(a.imagenes[0]);
    return { ...a, ancho, alto, imagenes: a.imagenes.map((_, i) => `../../secuencias/biblioteca/${a.nombre}/${i + 1}.png`) };
  });
  return `<!doctype html><html lang="es"><meta charset="utf-8"><meta name="viewport" content="width=device-width">
<title>Biblioteca de animaciones</title>
<!-- La hace secuencias/montar.mjs: no se edita a mano. -->
<style>
body{font:18px/1.4 system-ui,sans-serif;margin:0;padding:32px;background:#fff;color:#000}h1{font-weight:400;margin:0 0 24px}
main{display:grid;grid-template-columns:repeat(auto-fit,minmax(min(100%,420px),1fr));gap:32px}figure{margin:0}
.dos{display:grid;grid-template-columns:1fr 1fr}.dos div{padding:24px 12px;background:#f2f2f2}.dos div+div{background:#000}
canvas{width:100%;image-rendering:pixelated;display:block}figcaption{padding-top:12px}small{display:block;color:#595959;font-size:16px}
</style><h1>Biblioteca de animaciones</h1><main></main><script>
for(const a of ${JSON.stringify(todas).replaceAll("<", "\\u003c")}){
  const f=document.createElement('figure'),d=document.createElement('div'),t=document.createElement('figcaption'),s=document.createElement('small');
  d.className='dos';const c=[0,1].map(()=>{const v=document.createElement('div'),k=document.createElement('canvas');k.width=a.ancho;k.height=a.alto;v.append(k);d.append(v);return k.getContext('2d')});
  t.textContent=a.titulo;s.textContent=a.imagenes.length+' imágenes de '+a.ancho+' × '+a.alto+', '+a.porSegundo+' por segundo. '+a.origen;t.append(s);f.append(d,t);document.querySelector('main').append(f);
  const im=a.imagenes.map(u=>{const i=new Image();i.src=u;return i});let n=0;
  const ver=i=>c.forEach(x=>{x.clearRect(0,0,a.ancho,a.alto);if(im[i])x.drawImage(im[i],0,0)});
  Promise.all(im.map(i=>i.decode())).then(()=>{if(matchMedia('(prefers-reduced-motion: reduce)').matches)ver(a.quieta-1);else setInterval(()=>ver(n++%(im.length+a.porSegundo)),1000/a.porSegundo)});
}
</script></html>
`;
}

if (process.argv[1] && import.meta.url === pathToFileURL(process.argv[1]).href) {
  montar(json(process.argv[2] ?? path.join(AQUI, "apps", "las-notas.json")));
  writeFileSync(path.join(RAIZ, "docs", "diseno", "biblioteca.html"), pagina());
}
