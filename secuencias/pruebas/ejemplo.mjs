// Hace docs/diseno/secuencias.html: la pieza de la web en espacios de distinta medida, con dibujos de prueba.
//   node secuencias/pruebas/ejemplo.mjs
import { readFileSync, writeFileSync } from "node:fs";
import { stripTypeScriptTypes } from "node:module";
import { pelota } from "./fotogramas.mjs";

const pieza = stripTypeScriptTypes(readFileSync(new URL("../web/secuencia.ts", import.meta.url), "utf8")).replace(/^export /gm, "");
const juego = (ancho, alto, fotogramas, bucle = true) => ({
  ficha: { ancho, alto, fotogramas, porSegundo: 12, bucle, quieto: 1 },
  imagenes: pelota(ancho, alto, fotogramas).map(b => `data:image/png;base64,${b.toString("base64")}`),
});
const juegos = { franja: juego(400, 80, 40), cuadro: juego(64, 64, 24), entrada: juego(160, 100, 24, false) };

writeFileSync(new URL("../../docs/diseno/secuencias.html", import.meta.url), `<!DOCTYPE html>
<html lang="es"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
<title>La pieza de animaciones</title>
<style>
*{box-sizing:border-box}body{margin:0;background:#fff;color:#000;font:400 17px/1.5 system-ui,sans-serif}
main{max-width:1100px;margin:0 auto;padding:36px 24px 80px}h1,h2{font-weight:300;letter-spacing:-.03em;line-height:1.15;margin:0}
h1{font-size:44px}h2{font-size:26px;margin:52px 0 6px}p{margin:0 0 16px;color:#5f5f5f;max-width:65ch}
button{height:48px;padding:0 22px;border:1px solid;border-radius:99px;background:none;font:inherit;cursor:pointer}
#lector{position:relative;background:#ebe2cc;color:#3b3226;overflow:hidden}#lector header{padding:16px 24px;font-size:20px}
.libros{display:grid;grid-template-columns:repeat(auto-fill,minmax(110px,1fr));gap:16px;padding:20px 24px 28px}.libros i{aspect-ratio:2/3;background:#cbbd9c}
#entrada{position:absolute;inset:0;cursor:pointer}#entrada secuencia-png{height:100%}
#hueco{resize:both;overflow:hidden;width:min(420px,100%);height:180px;min-width:80px;min-height:60px;max-width:100%;border:1px dashed #757575;padding:0}#hueco secuencia-png{height:100%}
.fila{display:flex;align-items:center;gap:20px;flex-wrap:wrap}
</style></head><body><main>
<h1>La misma pieza, en cualquier hueco</h1>
<p style="margin-top:14px">La pelota gris es de prueba. Cada espacio usa una carpeta de PNG numerados; la pieza se acomoda sola a la medida.</p>
<h2>En una app de lectura</h2><p>Arriba de los libros y al abrir. Es un dibujo inventado para la prueba, no la pantalla real de MI lector.</p>
<div id="lector"><header>Biblioteca</header><secuencia-png data-j="franja"></secuencia-png><div class="libros">${"<i></i>".repeat(8)}</div></div>
<p style="margin-top:14px"><button id="abrir">Volver a abrir</button></p>
<h2>Un hueco que tú estiras</h2><p>Arrastra la esquina de abajo a la derecha. Los cuadritos siguen nítidos y lo del centro siempre se ve.</p>
<div id="hueco"><secuencia-png data-j="franja" alto-fijo></secuencia-png></div>
<h2>Un rincón pequeño</h2><p>Por ejemplo, mientras algo carga.</p>
<div class="fila"><secuencia-png data-j="cuadro" style="width:64px"></secuencia-png><secuencia-png data-j="cuadro" style="width:128px"></secuencia-png><span>Descargando el libro…</span></div>
</main>
<script>{
${pieza}
const J=${JSON.stringify(juegos)};
const dar=e=>{const j=J[e.dataset.j];e.fuente={ficha:async()=>j.ficha,ruta:n=>j.imagenes[n-1]}};
document.querySelectorAll("secuencia-png").forEach(dar);
const abrir=()=>{document.getElementById("entrada")?.remove();const d=document.createElement("div"),e=document.createElement("secuencia-png");d.id="entrada";
 e.setAttribute("alto-fijo","");e.dataset.j="entrada";dar(e);const quitar=()=>d.remove();e.addEventListener("terminada",quitar);d.onclick=quitar;d.append(e);document.getElementById("lector").append(d)};
document.getElementById("abrir").onclick=abrir;abrir();
}</script></body></html>
`);
