"""Prepara las letras de las citas (app/src/main/assets/letras) a partir de las que ya usa MI lector.

    python scripts/letras-cita.py "C:/proyectos/MI lector/app/node_modules"

Android no abre woff2: se pasan a TTF, solo la cursiva normal y con un solo grosor. No descarga nada y no escribe en
MI lector. Hacen falta fontTools y Node, que trae el descompresor Brotli.

Todas son de licencia OFL. Lo que sale de aquí es una versión modificada, y varias tienen el nombre reservado (Plex,
Source, Gentium…): por eso el archivo no se presenta con su nombre original. Conserva sus avisos de autor.
"""
import subprocess
import sys
import types
from pathlib import Path

try:
    import brotli  # noqa: F401
except ImportError:
    ORDEN = "const t=[];process.stdin.on('data',d=>t.push(d)).on('end',()=>process.stdout.write(require('zlib').brotliDecompressSync(Buffer.concat(t))))"
    brotli = types.ModuleType("brotli")
    brotli.decompress = lambda datos: subprocess.run(["node", "-e", ORDEN], input=datos, capture_output=True, check=True).stdout
    brotli.error = Exception
    sys.modules["brotli"] = brotli

from fontTools.ttLib import TTFont
from fontTools.varLib import instancer

# Id del catálogo de MI lector: paquete y archivo.
LETRAS = {
    "newsreader": ("@fontsource-variable/newsreader", "newsreader-latin-opsz-italic"),
    "literata": ("@fontsource-variable/literata", "literata-latin-opsz-italic"),
    "source-serif": ("@fontsource-variable/source-serif-4", "source-serif-4-latin-opsz-italic"),
    "eb-garamond": ("@fontsource-variable/eb-garamond", "eb-garamond-latin-wght-italic"),
    "crimson": ("@fontsource-variable/crimson-pro", "crimson-pro-latin-wght-italic"),
    "spectral": ("@fontsource/spectral", "spectral-latin-400-italic"),
    "alegreya": ("@fontsource-variable/alegreya", "alegreya-latin-wght-italic"),
    "caslon": ("@fontsource/libre-caslon-text", "libre-caslon-text-latin-400-italic"),
    "gentium": ("@fontsource/gentium-book-plus", "gentium-book-plus-latin-400-italic"),
    "plex-serif": ("@fontsource/ibm-plex-serif", "ibm-plex-serif-latin-400-italic"),
    "atkinson": ("@fontsource-variable/atkinson-hyperlegible-next", "atkinson-hyperlegible-next-latin-wght-italic"),
}
CUERPO = 12  # el tamaño óptico, en las que lo tienen: el de una cita pequeña
NECESARIAS = "abcxyzABCXYZ0123456789áéíóúüñÁÉÍÓÚÜÑ¿?¡!«»“”‘’—–…,;:.()"

modulos = Path(sys.argv[1])
destino = Path(__file__).resolve().parent.parent / "app/src/main/assets/letras"
(destino / "licencias").mkdir(parents=True, exist_ok=True)
total = 0
for numero, (id, (paquete, archivo)) in enumerate(LETRAS.items(), start=1):
    letra = TTFont(modulos / paquete / "files" / f"{archivo}.woff2")
    if "fvar" in letra:
        ejes = {e.axisTag: e for e in letra["fvar"].axes}
        fijo = {"wght": 400, "opsz": CUERPO}
        letra = instancer.instantiateVariableFont(
            letra, {eje: max(e.minValue, min(e.maxValue, fijo.get(eje, e.defaultValue))) for eje, e in ejes.items()},
        )
    letra.flavor = None
    nombres = letra["name"]
    avisos = [n for n in nombres.names if n.nameID in (0, 8, 9, 11, 12, 13, 14)]
    nombres.names = avisos
    familia = f"Letra de cita {numero}"
    for clave, texto in {1: familia, 2: "Italic", 3: f"{familia} Italic", 4: f"{familia} Italic", 6: f"LetraDeCita{numero}-Italic"}.items():
        nombres.setName(texto, clave, 3, 1, 0x409)
    faltan = [c for c in NECESARIAS if ord(c) not in letra.getBestCmap()]
    salida = destino / f"{id}.ttf"
    letra.save(salida)
    licencia = (modulos / paquete / "LICENSE").read_text(encoding="utf-8").strip()
    aviso = str(nombres.getDebugName(0) or "").strip()
    (destino / "licencias" / f"{id}.txt").write_text(
        f"{aviso}\n\nVersión modificada para Las notas: solo la cursiva, en TTF y con otro nombre interno.\n\n{licencia}\n", encoding="utf-8", newline="\n",
    )
    total += salida.stat().st_size
    print(f"{id:13} {salida.stat().st_size:7} bytes  faltan: {''.join(faltan) or 'nada'}  | {aviso[:150]}")
print("total", total)
