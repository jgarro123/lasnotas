// Animaciones hechas con PNG numerados, para apps web (MI lector). Un solo archivo y sin dependencias.
// Uso, medidas y formato de la carpeta: secuencias/LEEME.md en el repositorio de Las notas.
//
//   <secuencia-png src="/secuencias/franja"></secuencia-png>
//
// Atributos:
//   src        carpeta que dejó preparar.mjs
//   entera     se ve completa; sin él, cubre el ancho y recorta lo que sobre
//   alto-fijo  el alto lo pone el CSS; sin él, es el que corresponde al ancho
//   quieta     no se mueve
// Avisa con el evento "terminada" cuando acaba una que no se repite. También si no se puede ver o mover,
// para que la app nunca se quede esperándola. Si falta o está dañada, no ocupa sitio.

export interface Ficha {
  ancho: number; alto: number; fotogramas: number; porSegundo: number;
  bucle: boolean;
  /** La que se ve cuando no se puede mover, desde 1. */
  quieto: number;
}

/** De dónde salen la ficha y las imágenes. Por defecto, de la carpeta `src`. */
export interface Fuente { ficha(): Promise<unknown>; ruta(numero: number): string }

export function leerFicha(dato: unknown): Ficha {
  const d = dato as Partial<Ficha> | null;
  const f = { bucle: true, quieto: 1, ...d } as Ficha;
  const entero = (n: unknown, max: number) => Number.isInteger(n) && (n as number) >= 1 && (n as number) <= max;
  if (!entero(f.ancho, 1e6) || !entero(f.alto, 1e6) || f.ancho * f.alto > 1e6 || !entero(f.fotogramas, 2000) ||
    !entero(f.porSegundo, 30) || !entero(f.quieto, f.fotogramas)) throw new Error("secuencia.json no es válido");
  return f;
}

/** Píxeles de pantalla por cada píxel del dibujo. Siempre entero: con decimales unos saldrían más anchos que otros. */
export function escala(f: Ficha, entera: boolean, ancho: number, alto?: number): number {
  const k = entera
    ? Math.min(Math.floor(ancho / f.ancho), alto === undefined ? Infinity : Math.floor(alto / f.alto))
    : Math.max(Math.ceil(ancho / f.ancho), alto === undefined ? 1 : Math.ceil(alto / f.alto));
  return Math.max(1, k);
}

const archivo = (n: number) => `${String(n).padStart(4, "0")}.png`;
const deCarpeta = (src: string): Fuente => ({
  async ficha() {
    const r = await fetch(`${src}/secuencia.json`);
    if (!r.ok) throw new Error(`No está ${src}`);
    return r.json();
  },
  ruta: n => `${src}/${archivo(n)}`,
});

// En las pruebas sin navegador puede no existir.
const Base: typeof HTMLElement = typeof HTMLElement === "undefined" ? (class {} as typeof HTMLElement) : HTMLElement;

export class SecuenciaPng extends Base {
  static observedAttributes = ["src", "entera", "alto-fijo", "quieta"];

  private lona!: HTMLCanvasElement;
  private propia: Fuente | null = null;
  private f: Ficha | null = null;
  private numero = 0; // la que se ve; 0 si aún ninguna
  private terminada = false;
  private aLaVista = false;
  private reloj: ReturnType<typeof setTimeout> | undefined;
  private vuelta = 0; // cambia al parar: lo que venga de antes ya no cuenta
  private andando = false;
  private tamano: ResizeObserver | undefined;
  private vista: IntersectionObserver | undefined;
  private menos: MediaQueryList | undefined;
  private revisar = () => this.decidir();

  /** Para dar las imágenes de otra manera que en una carpeta. */
  set fuente(f: Fuente) { this.propia = f; if (this.isConnected) this.abrir(); }

  connectedCallback() {
    this.lona ??= document.createElement("canvas");
    this.style.display ||= "block";
    this.style.overflow = "hidden";
    this.style.position ||= "relative";
    if (!this.hasAttribute("aria-label")) this.setAttribute("aria-hidden", "true"); // un adorno
    else this.setAttribute("role", "img");
    this.lona.style.cssText = "position:absolute;image-rendering:pixelated;max-width:none";
    this.append(this.lona);
    this.menos = matchMedia("(prefers-reduced-motion: reduce)");
    this.menos.addEventListener("change", this.revisar);
    document.addEventListener("visibilitychange", this.revisar);
    this.tamano = new ResizeObserver(() => this.acomodar());
    this.tamano.observe(this);
    this.vista = new IntersectionObserver(e => { this.aLaVista = e[e.length - 1].isIntersecting; this.decidir(); });
    this.vista.observe(this);
    this.abrir();
  }

  /** Al quitarla de la página no queda nada: ni temporizador ni imágenes. */
  disconnectedCallback() {
    this.parar();
    this.menos?.removeEventListener("change", this.revisar);
    document.removeEventListener("visibilitychange", this.revisar);
    this.tamano?.disconnect();
    this.vista?.disconnect();
    this.lona.width = this.lona.height = 0;
    this.lona.remove();
    this.f = null;
  }

  attributeChangedCallback(cual: string, antes: string | null, ahora: string | null) {
    if (!this.isConnected || !this.tamano || antes === ahora) return;
    if (cual === "src") this.abrir();
    else if (cual === "quieta") this.decidir();
    else this.acomodar();
  }

  private async abrir() {
    this.parar();
    this.f = null;
    this.numero = 0;
    this.terminada = false;
    const mia = this.vuelta;
    const fuente = this.propia ?? deCarpeta((this.getAttribute("src") ?? "").replace(/\/$/, ""));
    try {
      const f = leerFicha(await fuente.ficha());
      if (mia !== this.vuelta) return;
      this.f = f;
      this.lona.width = f.ancho;
      this.lona.height = f.alto;
      this.lona.style.display = "";
      this.acomodar();
      await this.pintar(this.puede() ? 1 : f.quieto, fuente, mia);
      this.decidir();
    } catch (e) { this.fallar(e, mia); }
  }

  private puede() {
    return !this.terminada && !this.hasAttribute("quieta") && !this.menos?.matches;
  }

  /** Arranca o para según lo que pase. Una que no se repite y no puede moverse se da por terminada. */
  private decidir() {
    if (!this.f || !this.numero) return;
    if (!this.puede()) {
      this.parar();
      if (!this.f.bucle && !this.hasAttribute("quieta")) this.acabar();
    } else if (!this.aLaVista || document.hidden) this.parar();
    else if (!this.andando) this.andar();
  }

  private parar() {
    this.vuelta++;
    this.andando = false;
    clearTimeout(this.reloj);
  }

  private andar() {
    const f = this.f!, mia = this.vuelta, pausa = 1000 / f.porSegundo;
    const fuente = this.propia ?? deCarpeta((this.getAttribute("src") ?? "").replace(/\/$/, ""));
    this.andando = true;
    let cuando = performance.now() + pausa;
    const paso = async () => {
      if (this.numero === f.fotogramas && !f.bucle) { this.parar(); this.acabar(); return; }
      try {
        // Solo se prepara la siguiente: la memoria no depende de cuántas haya.
        await this.pintar(this.numero % f.fotogramas + 1, fuente, mia, () => cuando - performance.now());
        if (mia !== this.vuelta) return;
        cuando = Math.max(cuando + pausa, performance.now()); // si se retrasó, no corre para alcanzar
        paso();
      } catch (e) { this.fallar(e, mia); }
    };
    // La última de una que no se repite también se ve su tiempo.
    if (this.numero === f.fotogramas && !f.bucle) this.reloj = setTimeout(paso, pausa);
    else paso();
  }

  private async pintar(n: number, fuente: Fuente, mia: number, falta?: () => number) {
    const imagen = new Image();
    imagen.src = fuente.ruta(n);
    await imagen.decode();
    const f = this.f;
    if (mia !== this.vuelta || !f) return;
    if (imagen.naturalWidth !== f.ancho || imagen.naturalHeight !== f.alto) throw new Error(`La imagen ${n} no mide lo mismo`);
    const espera = falta?.() ?? 0;
    if (espera > 0) await new Promise<void>(r => { this.reloj = setTimeout(r, espera); });
    if (mia !== this.vuelta) return;
    const c = this.lona.getContext("2d");
    if (!c) throw new Error("Sin lienzo");
    c.clearRect(0, 0, f.ancho, f.alto);
    c.drawImage(imagen, 0, 0);
    this.numero = n;
    if (n === f.fotogramas && !f.bucle && falta) await new Promise<void>(r => { this.reloj = setTimeout(r, 1000 / f.porSegundo); });
  }

  private acomodar() {
    const f = this.f, dpr = window.devicePixelRatio || 1, ancho = Math.round(this.clientWidth * dpr);
    if (!f || !ancho) return;
    const fijo = this.hasAttribute("alto-fijo"), entera = this.hasAttribute("entera");
    const k = escala(f, entera, ancho, fijo ? Math.round(this.clientHeight * dpr) : undefined);
    if (!fijo) this.style.height = `${f.alto * k / dpr}px`;
    const alto = fijo ? Math.round(this.clientHeight * dpr) : f.alto * k;
    Object.assign(this.lona.style, {
      width: `${f.ancho * k / dpr}px`, height: `${f.alto * k / dpr}px`,
      left: `${Math.round((ancho - f.ancho * k) / 2) / dpr}px`, top: `${Math.round((alto - f.alto * k) / 2) / dpr}px`,
    });
  }

  private acabar() {
    if (this.terminada) return;
    this.terminada = true;
    this.dispatchEvent(new CustomEvent("terminada"));
  }

  private fallar(e: unknown, mia: number) {
    if (mia !== this.vuelta) return;
    console.warn("Secuencia:", e);
    this.parar();
    if (!this.numero) { // ni siquiera se vio la primera
      this.f = null;
      this.lona.style.display = "none";
      if (!this.hasAttribute("alto-fijo")) this.style.height = "0";
    }
    this.acabar();
  }
}

if (typeof customElements !== "undefined" && !customElements.get("secuencia-png")) customElements.define("secuencia-png", SecuenciaPng);
