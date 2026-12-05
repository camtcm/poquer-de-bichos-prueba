// Estado de la interfaz y clics. Las reglas las valida el servidor

import { conectar, sesion } from "./conexion.js";
import { dibujar } from "./pantallas.js";

const raiz = document.getElementById("app");
const TIEMPO_AVISO = 4000; // ms

const app = {
  conectado: false,
  sala: null, // último estado del servidor
  aviso: null, // error temporal
  recuperable: null, // { codigo, ficha } de una pestaña cerrada
  ui: {
    nombre: "",
    codigo: new URLSearchParams(location.search).get("sala") ?? "", // enlace de invitación
    carta: null, // índice en la mano
    receptor: null,
    declaracion: null,
    reglas: false,
    enlaceCopiado: false,
    confirmarFin: false,
    mensaje: "", // texto del chat
    chatAbierto: false,
    chatVisto: 0, // último mensaje leído
    rondaNueva: false, // anima la carta revelada
  },
};

// Mensajes del servidor

const enviar = conectar({
  alCambiarConexion(conectado) {
    app.conectado = conectado;
    render();
  },

  alMensaje(mensaje) {
    switch (mensaje.tipo) {
      case "sesion":
        sesion.guardar(mensaje.codigo, mensaje.ficha);
        break;
      case "estado":
        recibirEstado(mensaje);
        break;
      case "sinSala":
        // si no estaba en una sala, el servidor rechazó la sesión guardada
        if (app.sala) sesion.borrar();
        else sesion.olvidar();
        app.sala = null;
        mostrarAviso(mensaje.mensaje);
        break;
      case "aviso":
      case "error":
        mostrarAviso(mensaje.mensaje);
        break;
    }
    render();
  },
});

function recibirEstado(nuevo) {
  const anterior = app.sala?.partida;
  const actual = nuevo.partida;
  // Si la jugada avanzó, se borran las selecciones
  if (momento(anterior) !== momento(actual)) {
    app.ui.carta = null;
    app.ui.receptor = null;
    // al pasar se deja la misma declaración
    app.ui.declaracion = actual?.oferta?.mirando ? actual.oferta.declaracion : null;
    app.ui.confirmarFin = false;
  }
  if (!app.sala) app.aviso = null; // al entrar se borra el error anterior
  // Con el chat abierto los mensajes cuentan como leídos
  if (!app.sala || app.ui.chatAbierto) app.ui.chatVisto = ultimoMensaje(nuevo);
  app.ui.rondaNueva = Boolean(anterior && actual && anterior.ronda !== actual.ronda);
  app.sala = nuevo;
}

// Número del último mensaje del chat (0 si no hay)
function ultimoMensaje(sala) {
  return sala.chat.at(-1)?.numero ?? 0;
}

const enfocarChat = () => queueMicrotask(() => document.getElementById("mensaje")?.focus());

// para saber si la partida cambió
function momento(partida) {
  if (!partida) return "sin partida";
  return [partida.ronda, partida.fase, partida.turno, partida.oferta?.pasos.length, partida.oferta?.mirando].join("|");
}

let temporizadorAviso = null;
function mostrarAviso(texto) {
  app.aviso = texto;
  clearTimeout(temporizadorAviso);
  temporizadorAviso = setTimeout(() => {
    app.aviso = null;
    render();
  }, TIEMPO_AVISO);
}

// Acciones (cada botón tiene data-accion con el nombre de una de estas funciones)

const acciones = {
  crear: () => enviar({ tipo: "crear", nombre: app.ui.nombre }),
  unirse: () => enviar({ tipo: "unirse", codigo: app.ui.codigo, nombre: app.ui.nombre }),
  iniciar: () => enviar({ tipo: "iniciar" }),
  salir() {
    sesion.olvidar();
    enviar({ tipo: "salir" });
  },
  // Retoma la sesión de una pestaña cerrada
  volverAPartida: () => enviar({ tipo: "reconectar", ...app.recuperable }),
  volverASala: () => enviar({ tipo: "volverASala" }),

  elegirCarta: (datos) => (app.ui.carta = Number(datos.indice)),
  elegirReceptor: (datos) => (app.ui.receptor = datos.id),
  elegirDeclaracion: (datos) => (app.ui.declaracion = datos.bicho),

  ofrecer: () =>
    enviar({
      tipo: "ofrecer",
      carta: app.sala.partida.tuMano[app.ui.carta],
      receptor: app.ui.receptor,
      declaracion: app.ui.declaracion,
    }),
  responder: (datos) => enviar({ tipo: "responder", esVerdad: datos.valor === "verdad" }),
  mirar: () => enviar({ tipo: "mirar" }),
  pasar: () => enviar({ tipo: "pasar", receptor: app.ui.receptor, declaracion: app.ui.declaracion }),

  abrirChat() {
    app.ui.chatAbierto = true;
    app.ui.chatVisto = ultimoMensaje(app.sala);
    enfocarChat();
  },
  cerrarChat: () => (app.ui.chatAbierto = false),
  enviarChat() {
    const texto = app.ui.mensaje.trim();
    if (texto) enviar({ tipo: "chat", texto });
    app.ui.mensaje = "";
    enfocarChat();
  },

  abrirReglas: () => (app.ui.reglas = true),
  cerrarReglas: () => (app.ui.reglas = false),
  pedirFin: () => (app.ui.confirmarFin = true),
  cancelarFin: () => (app.ui.confirmarFin = false),

  copiarEnlace() {
    const enlace = `${location.origin}/?sala=${app.sala.codigo}`;
    navigator.clipboard?.writeText(enlace).then(() => {
      app.ui.enlaceCopiado = true;
      render();
    });
    if (!navigator.clipboard) mostrarAviso(enlace);
  },
};

raiz.addEventListener("click", (evento) => {
  const elemento = evento.target.closest("[data-accion]");
  if (!elemento || elemento.disabled) return;
  // Clic en el fondo cierra las reglas; clic dentro, no
  if (elemento.classList.contains("velo") && evento.target !== elemento) return;
  acciones[elemento.dataset.accion](elemento.dataset);
  render();
});

// los campos se guardan sin redibujar para no cortar lo que se escribe
raiz.addEventListener("input", (evento) => {
  const campo = evento.target.dataset.campo;
  if (campo) app.ui[campo] = evento.target.value;
});

raiz.addEventListener("keydown", (evento) => {
  const campo = evento.target.dataset.campo;
  if (evento.key !== "Enter" || !campo) return;
  const alPulsarEnter = { nombre: "crear", codigo: "unirse", mensaje: "enviarChat" };
  acciones[alPulsarEnter[campo]]();
  render();
});

// Dibujo

function render() {
  // Guarda foco, cursor y scroll para restaurarlos
  const activo = document.activeElement;
  const campoActivo = activo?.id;
  const cursor = activo?.tagName === "INPUT" ? [activo.selectionStart, activo.selectionEnd] : null;
  const desplazamiento = document.getElementById("mano")?.scrollLeft ?? 0;

  app.recuperable = app.sala ? null : sesion.recuperable();
  raiz.innerHTML = dibujar(app);
  app.ui.rondaNueva = false;

  const campo = campoActivo && document.getElementById(campoActivo);
  if (campo) {
    campo.focus();
    if (cursor && campo.tagName === "INPUT") campo.setSelectionRange(...cursor);
  }
  // El chat baja al último mensaje
  const mensajes = document.getElementById("chat-mensajes");
  if (mensajes) mensajes.scrollTop = mensajes.scrollHeight;
  const mano = document.getElementById("mano");
  if (mano) mano.scrollLeft = desplazamiento;
}

render();
