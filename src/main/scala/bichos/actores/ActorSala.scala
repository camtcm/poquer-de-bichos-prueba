package bichos.actores

import bichos.juego.*
import bichos.red.Json
import org.apache.pekko.actor.typed.{ActorRef, Behavior}
import org.apache.pekko.actor.typed.scaladsl.Behaviors
import java.util.UUID
import scala.concurrent.duration.*
import scala.util.Random

// Cada sala procesa un mensaje a la vez, por eso no hacen falta candados
object ActorSala:

  type RefJugador = ActorRef[ActorJugador.Mensaje]

  enum Mensaje:
    case Unirse(nombre: String, jugador: RefJugador)
    case Reconectar(ficha: String, jugador: RefJugador)
    case Desconectar(jugador: RefJugador)
    case Salir(jugador: RefJugador)
    case Iniciar(jugador: RefJugador)
    case VolverASala(jugador: RefJugador)
    case Jugar(jugador: RefJugador, accion: Accion)
    case Chat(jugador: RefJugador, texto: String)
    case Inactividad
  import Mensaje.*

  // ficha sirve para reconectarse; conexion es None si se desconectó
  case class Miembro(id: String, nombre: String, ficha: String, conexion: Option[RefJugador])

  case class Estado(
      codigo: String,
      miembros: Vector[Miembro],
      partida: Option[Partida],
      creados: Int,
      chat: Vector[Json.MensajeChat] = Vector.empty
  ):
    def enJuego: Boolean            = partida.exists(!_.terminada)
    def conectados: Vector[Miembro] = miembros.filter(_.conexion.isDefined)

    // el conectado más antiguo
    def anfitrion: Option[String] = conectados.headOption.map(_.id)

    def miembroDe(jugador: RefJugador): Option[Miembro] = miembros.find(_.conexion.contains(jugador))
    def esAnfitrion(jugador: RefJugador): Boolean       = miembroDe(jugador).map(_.id) == anfitrion

    def conMiembro(miembro: Miembro): Estado =
      copy(miembros = miembros.map(m => if m.id == miembro.id then miembro else m))

  val tiempoMaximoInactiva: FiniteDuration = 2.hours
  val largoMaximoNombre                    = 16
  val largoMaximoChat                      = 200
  val mensajesGuardados                    = 30

  def apply(codigo: String): Behavior[Mensaje] =
    Behaviors.setup { contexto =>
      // si nadie la usa en un rato, se cierra
      contexto.setReceiveTimeout(tiempoMaximoInactiva, Inactividad)
      activa(Estado(codigo, Vector.empty, None, 0))
    }

  private def activa(estado: Estado): Behavior[Mensaje] =
    Behaviors.receive { (contexto, mensaje) =>
      mensaje match
        case Unirse(nombre, jugador) =>
          agregarMiembro(estado, nombre, jugador, UUID.randomUUID().toString) match
            case Left(motivo) =>
              rechazar(jugador, motivo)
              if estado.miembros.isEmpty then Behaviors.stopped else Behaviors.same
            case Right(nuevo) =>
              val miembro = nuevo.miembros.last
              jugador ! ActorJugador.Mensaje.EntroASala(contexto.self, Json.sesion(nuevo.codigo, miembro.id, miembro.ficha))
              continuar(nuevo)

        case Reconectar(ficha, jugador) =>
          estado.miembros.find(_.ficha == ficha) match
            case None =>
              jugador ! ActorJugador.Mensaje.Enviar(Json.sinSala("Tu sesión ya no es válida."))
              Behaviors.same
            case Some(miembro) =>
              // si la ficha ya estaba abierta en otra ventana, esa se saca
              miembro.conexion.filter(_ != jugador).foreach { anterior =>
                anterior ! ActorJugador.Mensaje.SalioDeSala(Json.sinSala("Tu sesión se abrió en otra ventana."))
              }
              jugador ! ActorJugador.Mensaje.EntroASala(contexto.self, Json.sesion(estado.codigo, miembro.id, ficha))
              continuar(estado.conMiembro(miembro.copy(conexion = Some(jugador))))

        case Desconectar(jugador) =>
          // no pierde su lugar ni su turno
          estado.miembroDe(jugador) match
            case Some(miembro) => continuar(estado.conMiembro(miembro.copy(conexion = None)))
            case None          => Behaviors.same

        case Salir(jugador) =>
          estado.miembroDe(jugador) match
            case None => Behaviors.same
            case Some(miembro) =>
              jugador ! ActorJugador.Mensaje.SalioDeSala(Json.sinSala("Saliste de la sala."))
              val quedan = estado.miembros.filterNot(_.id == miembro.id)
              if quedan.isEmpty then Behaviors.stopped
              else if estado.enJuego then
                // sin sus cartas no se puede seguir, todos regresan a la sala
                val nuevo = estado.copy(miembros = quedan.filter(_.conexion.isDefined), partida = None)
                avisar(nuevo, s"${miembro.nombre} abandonó la partida.")
                continuar(nuevo)
              else continuar(estado.copy(miembros = quedan))

        case Iniciar(jugador) =>
          iniciarPartida(estado, jugador, Random.nextLong()) match
            case Right(nuevo) => continuar(nuevo)
            case Left(motivo) =>
              rechazar(jugador, motivo)
              Behaviors.same

        case VolverASala(jugador) =>
          // los desconectados pierden su lugar
          if estado.esAnfitrion(jugador) then continuar(estado.copy(miembros = estado.conectados, partida = None))
          else
            rechazar(jugador, "Solo el anfitrión puede volver a la sala de espera.")
            Behaviors.same

        case Jugar(jugador, accion) =>
          aplicarJugada(estado, jugador, accion) match
            case Right(nuevo) => continuar(nuevo)
            case Left(motivo) =>
              rechazar(jugador, motivo)
              Behaviors.same

        case Chat(jugador, texto) =>
          agregarChat(estado, jugador, texto) match
            case Right(nuevo) => continuar(nuevo)
            case Left(motivo) =>
              rechazar(jugador, motivo)
              Behaviors.same

        case Inactividad =>
          estado.conectados.flatMap(_.conexion).foreach { jugador =>
            jugador ! ActorJugador.Mensaje.SalioDeSala(Json.sinSala("La sala se cerró por inactividad."))
          }
          Behaviors.stopped
    }

  // manda el estado a todos
  private def continuar(estado: Estado): Behavior[Mensaje] =
    difundir(estado)
    activa(estado)

  // cada jugador recibe solo lo que puede ver
  private def difundir(estado: Estado): Unit =
    val participantes = estado.miembros.map(m => Json.Participante(m.id, m.nombre, m.conexion.isDefined))
    for
      miembro  <- estado.miembros
      conexion <- miembro.conexion
    do
      conexion ! ActorJugador.Mensaje.Enviar(
        Json.estado(estado.codigo, participantes, estado.anfitrion, estado.partida, estado.chat, para = miembro.id)
      )

  private def avisar(estado: Estado, texto: String): Unit =
    estado.conectados.flatMap(_.conexion).foreach(_ ! ActorJugador.Mensaje.Enviar(Json.aviso(texto)))

  private def rechazar(jugador: RefJugador, motivo: String): Unit =
    jugador ! ActorJugador.Mensaje.Enviar(Json.error(motivo))

  // Funciones puras sobre el estado

  def agregarMiembro(estado: Estado, nombre: String, jugador: RefJugador, ficha: String): Either[String, Estado] =
    val limpio = nombre.trim
    // si está llena, se liberan los lugares de los desconectados
    val miembros =
      if estado.miembros.size >= Reglas.maxJugadores then estado.conectados else estado.miembros

    if limpio.isEmpty then Left("Escribe tu nombre.")
    else if limpio.length > largoMaximoNombre then Left(s"El nombre puede tener hasta $largoMaximoNombre letras.")
    else if estado.partida.isDefined then Left("Esa sala ya está jugando una partida.")
    else if estado.miembroDe(jugador).isDefined then Left("Ya estás en la sala.")
    else if miembros.exists(_.nombre.equalsIgnoreCase(limpio)) then Left("Ya hay alguien con ese nombre en la sala.")
    else if miembros.size >= Reglas.maxJugadores then Left("La sala está llena.")
    else
      val miembro = Miembro(s"j${estado.creados + 1}", limpio, ficha, Some(jugador))
      Right(estado.copy(miembros = miembros :+ miembro, creados = estado.creados + 1))

  def iniciarPartida(estado: Estado, jugador: RefJugador, semilla: Long): Either[String, Estado] =
    if !estado.esAnfitrion(jugador) then Left("Solo el anfitrión puede iniciar la partida.")
    else if estado.enJuego then Left("Ya hay una partida en curso.")
    else
      val jugadores = estado.conectados
      Reglas
        .nuevaPartida(jugadores.map(m => (m.id, m.nombre)), semilla)
        .map(partida => estado.copy(miembros = jugadores, partida = Some(partida)))

  def aplicarJugada(estado: Estado, jugador: RefJugador, accion: Accion): Either[String, Estado] =
    (estado.miembroDe(jugador), estado.partida) match
      case (None, _)       => Left("No estás en esta sala.")
      case (_, None)       => Left("La partida todavía no empezó.")
      case (Some(miembro), Some(partida)) =>
        Reglas.jugar(partida, miembro.id, accion).map(nueva => estado.copy(partida = Some(nueva)))

  def agregarChat(estado: Estado, jugador: RefJugador, texto: String): Either[String, Estado] =
    val limpio = texto.trim
    estado.miembroDe(jugador) match
      case None                                    => Left("No estás en esta sala.")
      case _ if limpio.isEmpty                     => Left("Escribe un mensaje.")
      case _ if limpio.length > largoMaximoChat    => Left(s"El mensaje puede tener hasta $largoMaximoChat caracteres.")
      case Some(miembro) =>
        val numero  = estado.chat.lastOption.map(_.numero + 1).getOrElse(1)
        val mensaje = Json.MensajeChat(numero, miembro.id, miembro.nombre, limpio)
        Right(estado.copy(chat = (estado.chat :+ mensaje).takeRight(mensajesGuardados)))
