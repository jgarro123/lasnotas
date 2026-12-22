// node --test secuencias/pruebas/
import assert from "node:assert/strict";
import { existsSync, mkdtempSync, readFileSync, readdirSync, rmSync, writeFileSync } from "node:fs";
import { tmpdir } from "node:os";
import path from "node:path";
import { test } from "node:test";
import { escala, leerFicha } from "../web/secuencia.ts";
import { preparar, revisar } from "../preparar.mjs";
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
