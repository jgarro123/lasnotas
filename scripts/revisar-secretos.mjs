// Detector de secretos: falla si algún archivo que va (o iría) al repositorio contiene
// credenciales. Se ejecuta al publicar y antes de cada commit (scripts/git-hooks/pre-commit).
// El repositorio es público: esto es la última barrera contra una filtración por descuido.
import { execSync } from "node:child_process";
import { readFileSync } from "node:fs";
import path from "node:path";
import { fileURLToPath } from "node:url";

const raiz = path.resolve(path.dirname(fileURLToPath(import.meta.url)), "..");
process.chdir(raiz);

// Archivos versionados + archivos nuevos que no están ignorados (los que entrarían en el próximo commit).
const archivos = execSync("git ls-files --cached --others --exclude-standard", { encoding: "utf8" })
  .split("\n")
  .filter(Boolean);

// Archivos que nunca deben estar en el repositorio, tengan lo que tengan.
const NOMBRES_PROHIBIDOS = [/^(work|outputs)\//i, /\.(apk|aab|apks|zip)$/i, /\.jks$/i, /\.keystore$/i, /(^|\/)keystore\.properties$/i, /(^|\/)\.env\.local$/i, /client_secret[^/]*\.json$/i];

// Contenidos que delatan un secreto real.
const PATRONES = [
  { nombre: "secreto de cliente OAuth de Google", re: /GOCSPX-[A-Za-z0-9_-]{10,}/ },
  { nombre: "token de acceso de Google", re: /ya29\.[A-Za-z0-9_-]{20,}/ },
  { nombre: "token de renovación de Google", re: /\b1\/\/[A-Za-z0-9_-]{30,}/ },
  { nombre: "token de GitHub", re: /\bgh[pousr]_[A-Za-z0-9]{30,}/ },
  { nombre: "clave privada", re: /-----BEGIN [A-Z ]*PRIVATE KEY-----/ },
  { nombre: "contraseña de la clave de firma", re: /^password=\S+/m },
];

const EXCLUIDOS = new Set(["scripts/revisar-secretos.mjs"]);
const hallazgos = [];

for (const archivo of archivos) {
  if (EXCLUIDOS.has(archivo)) continue;
  if (NOMBRES_PROHIBIDOS.some((re) => re.test(archivo))) {
    hallazgos.push(`${archivo}: este archivo nunca debe subirse al repositorio`);
    continue;
  }
  let texto;
  try {
    texto = readFileSync(archivo, "utf8");
  } catch {
    continue; // borrado en disco o ilegible
  }
  if (texto.includes("\u0000")) continue; // binario (imágenes, jar…)
  for (const { nombre, re } of PATRONES) {
    if (re.test(texto)) hallazgos.push(`${archivo}: parece contener un ${nombre}`);
  }
}

if (hallazgos.length) {
  console.error("✗ Detector de secretos: se encontraron posibles credenciales:\n");
  for (const h of hallazgos) console.error(`  - ${h}`);
  console.error("\nSácalas del archivo (o añádelo a .gitignore) antes de continuar.");
  process.exit(1);
}
console.log(`✓ Detector de secretos: ${archivos.length} archivos revisados, sin credenciales.`);
