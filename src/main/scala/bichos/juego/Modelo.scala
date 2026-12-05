package bichos.juego

// Todo es inmutable: cada jugada crea una Partida nueva

// una carta es solo un Bicho
enum Bicho:
  case Arana, Cucaracha, Sapo, Mosca, Rata, Escorpion, Murcielago, Chinche

case class Jugador(
    id: String,
    nombre: String,
    mano: Vector[Bicho], // solo la ve su dueño
    penalizaciones: Vector[Bicho] // las ven todos
)

// quién pasa la carta, a quién y qué animal dice
case class Paso(de: String, a: String, declaracion: Bicho)

// la carta que se está pasando en la ronda
case class Oferta(
    carta: Bicho,
    pasos: Vector[Paso], // el último es el actual
    mirando: Boolean // el receptor ya la miró
):
  def oferente: String    = pasos.last.de
  def receptor: String    = pasos.last.a
  def declaracion: Bicho  = pasos.last.declaracion

  def vieron: Vector[String] =
    pasos.map(_.de) ++ (if mirando then Vector(receptor) else Vector.empty)

// resultado de la última ronda
case class Resolucion(
    carta: Bicho,
    declaracion: Bicho,
    oferente: String,
    receptor: String,
    dijoVerdad: Boolean, // lo que contestó el receptor
    acerto: Boolean,
    penalizado: String
)

enum Motivo:
  case CuatroIguales(bicho: Bicho)
  case SinCartas

enum Fase:
  case EsperandoOferta(turno: String)
  case EsperandoRespuesta(oferta: Oferta) // el receptor contesta, o mira y la pasa
  case Terminada(perdedor: String, motivo: Motivo)

case class Partida(
    jugadores: Vector[Jugador],
    fase: Fase,
    ultima: Option[Resolucion],
    ronda: Int // empieza en 1
):
  def jugador(id: String): Option[Jugador] = jugadores.find(_.id == id)

  def terminada: Boolean = fase match
    case Fase.Terminada(_, _) => true
    case _                    => false

enum Accion:
  case Ofrecer(carta: Bicho, receptor: String, declaracion: Bicho)
  case Responder(esVerdad: Boolean)
  case Mirar
  case Pasar(receptor: String, declaracion: Bicho)
