// node --test secuencias/pruebas/
import assert from "node:assert/strict";
import { existsSync, mkdtempSync, readFileSync, readdirSync, rmSync, writeFileSync } from "node:fs";
import { tmpdir } from "node:os";
import path from "node:path";
import { test } from "node:test";
import { escala, leerFicha } from "../web/secuencia.ts";
import { preparar, revisar } from "../preparar.mjs";
import { montar } from "../montar.mjs";
import { escribirPng, pixeles } from "../png.mjs";
import { ajustar } from "../traer.mjs";
import { pelota, png } from "./fotogramas.mjs";

const buenas = pelota(40, 20, 4);
const con = (imagenes, nombre = i => `foto_${i + 1}.png`) => imagenes.map((datos, i) => ({ nombre: nombre(i), datos }));

test("ordena por número, no por letra", () => {
  const r = revisar(con(pelota(40, 20, 12)).reverse());
  assert.deepEqual(r.errores, []);
  assert.deepEqual(r.lista.map(x => x.numero), [1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12]);
  assert.deepEqual(r.ficha, { ancho: 40, alto: 20, fotogramas: 12, porSegundo: 12, bucle: true, quieto: 1 });
});

test("dice qué está mal, todo junto", () => {
  assert.match(revisar([]).errores[0], /No hay ningún PNG/);
  assert.match(revisar(con(buenas, i => `${[1, 2, 5, 6][i]}.png`)).errores[0], /Faltan las imágenes de la 3 a la 4/);
  assert.match(revisar(con(buenas, i => `${[1, 2, 2, 3][i]}.png`)).errores[0], /2 está repetido/);
  assert.match(revisar(con([...buenas, png(41, 20, () => 0)])).errores[0], /mide 41 × 20 y debe medir 40 × 20/);
  assert.equal(revisar(con(buenas), { medida: [400, 80] }).errores.length, 4);
  assert.match(revisar(con([buenas[0].subarray(0, -20)])).errores[0], /dañado|cortado/);
  assert.match(revisar([{ nombre: "1.png", datos: Buffer.from("un jpg disfrazado") }]).errores[0], /no es un PNG/);
  assert.match(revisar(con(buenas, () => "sin.png")).errores[0], /no tiene número/);
});

test("avisa si el bucle repite la primera", () => {
  assert.match(revisar(con([...buenas, buenas[0]])).avisos[0], /pausa/);
  assert.deepEqual(revisar(con([...buenas, buenas[0]]), { bucle: false }).avisos, []);
});

test("escribe la carpeta, la reemplaza entera y respeta lo ajeno", () => {
  const d = mkdtempSync(path.join(tmpdir(), "secuencias-"));
  try {
    const de = mkdtempSync(path.join(d, "arte-")), a = path.join(d, "app", "franja");
    con(pelota(40, 20, 6)).forEach(x => writeFileSync(path.join(de, x.nombre), x.datos));
    preparar(de, a, { fps: 8 });
    assert.equal(readdirSync(a).length, 7);
    rmSync(path.join(de, "foto_6.png"));
    preparar(de, a, {});
    assert.deepEqual(readdirSync(a), ["0001.png", "0002.png", "0003.png", "0004.png", "0005.png", "secuencia.json"]);
    leerFicha(JSON.parse(readFileSync(path.join(a, "secuencia.json"), "utf8")));
    rmSync(path.join(de, "foto_3.png"));
    assert.equal(preparar(de, a, {}).ficha, null);
    assert.equal(readdirSync(a).length, 6, "con errores no se toca lo que había");
    writeFileSync(path.join(a, "otra-cosa.txt"), "");
    con(pelota(40, 20, 6)).forEach(x => writeFileSync(path.join(de, x.nombre), x.datos));
    assert.equal(preparar(de, a, {}).ficha, null);
    assert.ok(existsSync(path.join(a, "otra-cosa.txt")));
  } finally { rmSync(d, { recursive: true, force: true }); }
});

test("la web escala igual que Android", () => {
  const f = leerFicha({ ancho: 400, alto: 80, fotogramas: 5, porSegundo: 10 });
  assert.equal(escala(f, false, 2400), 6);
  assert.equal(escala(f, false, 2401), 7);
  assert.equal(escala(f, false, 1200, 800), 10);
  assert.equal(escala(f, true, 2399, 1000), 5);
  assert.equal(escala(f, true, 100, 20), 1);
  for (const mala of [{}, null, { ancho: 4000, alto: 4000, fotogramas: 1, porSegundo: 12 }]) assert.throws(() => leerFicha(mala));
});

test("al traer un dibujo lo reduce, iguala el suelo y se salta las vacías", () => {
  const dibujo = { ancho: 6, alto: 4, px: Uint32Array.from({ length: 24 }, (_, i) => i % 5 ? 0x10203ff + i * 256 : 0) };
  const ampliar = (veces, dx, dy) => {
    const px = new Uint32Array(100 * 100);
    dibujo.px.forEach((v, i) => { for (let y = 0; y < veces; y++) for (let x = 0; x < veces; x++) px[(dy + Math.floor(i / 6) * veces + y) * 100 + dx + i % 6 * veces + x] = v; });
    return pixeles(escribirPng({ ancho: 100, alto: 100, px }));
  };
  const r = ajustar([ampliar(6, 8, 20), { ancho: 100, alto: 100, px: new Uint32Array(10000) }, ampliar(6, 8, 38)]);
  assert.equal(r.lado, 6);
  assert.equal(r.vacias, 1);
  assert.deepEqual(r.listas, [dibujo, dibujo]);
});

test("fija: ninguna se mueve ni se salta", () => {
  const con = (...puntos) => { const px = new Uint32Array(80); for (const [x, y] of puntos) for (const i of [0, 1, 10, 11]) px[y * 20 + x * 2 + i] = 0x112233ff; return { ancho: 10, alto: 8, px }; };
  const r = ajustar([con([1, 1], [2, 3]), con(), con([3, 2])], { fija: true });
  assert.deepEqual([r.lado, r.vacias, r.listas.length, r.listas[0].ancho, r.listas[0].alto], [2, 1, 3, 3, 3]);
  assert.deepEqual(r.listas.map(x => [...x.px].flatMap((v, i) => v ? [i] : [])), [[0, 7], [], [5]]);
});

test("con paleta o a todo color, los píxeles son los mismos", () => {
  const pocos = { ancho: 7, alto: 3, px: Uint32Array.from({ length: 21 }, (_, i) => [0, 0x123456ff, 0xabcdef80][i % 3]) };
  const muchos = { ancho: 30, alto: 20, px: Uint32Array.from({ length: 600 }, (_, i) => i * 0x1000 * 256 + 255 >>> 0) };
  assert.equal(escribirPng(pocos)[25], 3);
  assert.equal(escribirPng(muchos)[25], 6);
  for (const x of [pocos, muchos]) assert.deepEqual(pixeles(escribirPng(x)), x);
});

test("un sitio puede turnar varias, y las que se quitan no se quedan", () => {
  const d = mkdtempSync(path.join(tmpdir(), "turno-")), sitio = { medida: [400, 80], descanso: 1 };
  const leer = (...r) => JSON.parse(readFileSync(path.join(d, ...r), "utf8"));
  try {
    montar({ sitios: { arriba: { ...sitio, animacion: "orca" }, "otro-sitio": { ...sitio, animacion: "orca" } } }, d);
    montar({ sitios: { arriba: { ...sitio, animaciones: ["orca", { animacion: "orcas-isla", lugar: .25 }] } } }, d);
    assert.deepEqual(readdirSync(d), ["arriba-orca", "arriba-orcas-isla", "arriba.json", "otro-sitio"]);
    assert.deepEqual(leer("arriba.json"), { ancho: 400, alto: 80, animaciones: [{ carpeta: "arriba-orca", entrada: 7 }, { carpeta: "arriba-orcas-isla", entera: true, lugar: .25, entrada: 33 }] });
    for (const [n, ancho, alto, porSegundo, fotogramas] of [["orca", 400, 80, 6, 20], ["orcas-isla", 805, 261, 20, 200]]) {
      const f = leerFicha(leer(`arriba-${n}`, "secuencia.json"));
      assert.deepEqual([f.ancho, f.alto, f.porSegundo, f.fotogramas, f.bucle], [ancho, alto, porSegundo, fotogramas, false], "en un turno todas terminan");
    }
    assert.throws(() => montar({ sitios: { arriba: { ...sitio, animacion: "orca-corta", lugar: 2 } } }, d), /izquierda/);
    montar({ sitios: { arriba: { ...sitio, animaciones: ["orca-corta"] } } }, d);
    assert.deepEqual(readdirSync(d), ["arriba-orca-corta", "arriba.json", "otro-sitio"]);
  } finally { rmSync(d, { recursive: true, force: true }); }
});

test("Las notas lleva lo que dice su configuración", () => {
  const raiz = path.join(import.meta.dirname, "..", ".."), d = mkdtempSync(path.join(tmpdir(), "montada-"));
  try {
    const app = JSON.parse(readFileSync(path.join(raiz, "secuencias/apps/las-notas.json"), "utf8")), puesta = path.join(raiz, app.destino);
    montar(app, d);
    const todo = r => readdirSync(r, { recursive: true }).sort();
    assert.deepEqual(todo(puesta), todo(d));
    for (const n of todo(d).filter(x => /\.(png|json)$/.test(x))) {
      const [a, b] = [puesta, d].map(x => readFileSync(path.join(x, n)));
      n.endsWith(".png") ? assert.deepEqual(pixeles(a), pixeles(b)) : assert.deepEqual(JSON.parse(a), JSON.parse(b));
    }
  } finally { rmSync(d, { recursive: true, force: true }); }
});
