// WebSocket con reconexión automática

const CLAVE_SESION = "bichos.sesion";
const ESPERA_RECONEXION = 2000; // ms
const INTERVALO_PING = 25000;   // ms

function leerDe(almacen) {
  try {
    return JSON.parse(almacen.getItem(CLAVE_SESION));
  } catch {
    return null;
  }
}

// sessionStorage: volver a la sala al recargar
// localStorage: ofrecer «Volver a tu partida» en una pestaña nueva
export const sesion = {
  leer: () => leerDe(sessionStorage),
  guardar(codigo, ficha) {
    const texto = JSON.stringify({ codigo, ficha });
    sessionStorage.setItem(CLAVE_SESION, texto);
    localStorage.setItem(CLAVE_SESION, texto);
  },
  // solo esta pestaña
  borrar() {
    sessionStorage.removeItem(CLAVE_SESION);
  },
  // la sesión ya no sirve en ninguna pestaña
  olvidar() {
    sessionStorage.removeItem(CLAVE_SESION);
    localStorage.removeItem(CLAVE_SESION);
  },
  // sesión de una pestaña que se cerró
  recuperable: () => (leerDe(sessionStorage) ? null : leerDe(localStorage)),
};

// devuelve enviar(objeto)
export function conectar({ alMensaje, alCambiarConexion }) {
  let socket = null;

  function abrir() {
    // Mismo host que la página
    const protocolo = location.protocol === "https:" ? "wss" : "ws";
    socket = new WebSocket(`${protocolo}://${location.host}/ws`);

    socket.onopen = () => {
      alCambiarConexion(true);
      const guardada = sesion.leer();
      if (guardada) enviar({ tipo: "reconectar", codigo: guardada.codigo, ficha: guardada.ficha });
    };
    socket.onmessage = (evento) => alMensaje(JSON.parse(evento.data));
    socket.onclose = () => {
      alCambiarConexion(false);
      setTimeout(abrir, ESPERA_RECONEXION);
    };
  }

  function enviar(mensaje) {
    if (socket && socket.readyState === WebSocket.OPEN) socket.send(JSON.stringify(mensaje));
  }

  // ping para que Render no cierre la conexión
  setInterval(() => enviar({ tipo: "ping" }), INTERVALO_PING);

  abrir();
  return enviar;
}
