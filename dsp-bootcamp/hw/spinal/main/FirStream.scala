package newhope.bootcamp

import newhope.bootcamp.common.FirMath
import spinal.core._
import spinal.lib._

/** Gdzie wstawic rejestry na wyjsciu filtra. */
sealed trait Pipe
object Pipe {
  case object Direct extends Pipe // bez rejestrow
  case object M2S    extends Pipe // rejestr na valid i payload
  case object S2M    extends Pipe // rejestr na ready
  case object Full   extends Pipe // oba
}

/** A3: FIR z decymacja na `Stream`.
  *
  * `Stream[T]` to (valid, ready, payload). Backpressure z A1 dostajesz za darmo,
  * a dzialania na strumieniu (zmiana payloadu, odrzucanie, rejestry) to metody.
  *
  * Na wyjscie trafia co `decimation`-ta probka wyniku: te o numerach 0, D, 2D, ...
  * Pozostale sa liczone (historia musi sie przesuwac), ale odrzucane.
  *
  * Test: `sbt "testOnly bootcamp.a03_stream.FirStreamTest"`
  */
case class FirStream(
    coeffs: Seq[Int],
    decimation: Int = 1,
    pipe: Pipe = Pipe.M2S,
    dataWidth: Int = 16,
    coeffWidth: Int = 8
) extends Component {
  require(decimation >= 1)
  val outWidth = FirMath.outWidth(dataWidth, coeffWidth, coeffs.length)

  val io = new Bundle {
    val input  = slave(Stream(SInt(dataWidth bits)))
    val output = master(Stream(SInt(outWidth bits)))
  }

  // LUKA 1 ------------------------------------------------------------------
  // Jak w A2, ale warunek przesuwania to teraz transfer na wejsciu.
  // Stream ma na to gotowy sygnal: `fire` (= valid && ready).
  val history = History(io.input.payload, coeffs.length, when = io.input.fire, init = S(0, dataWidth bits))

  val sum = FirMath.sum(history, coeffs, coeffWidth, outWidth)

  // LUKA 2 ------------------------------------------------------------------
  // `drop` = True dla probek, ktore decymacja odrzuca.
  //   - dla decimation == 1 ma byc po prostu False (bez licznika),
  //   - w przeciwnym razie: Counter(decimation, inc = kiedyLiczyc) i porownanie
  //     jego `.value` z zerem.
  // To zwykly scalowy if/else: decyduje o tym, JAKI sprzet powstanie.
  val drop: Bool = ???

  // LUKA 3 ------------------------------------------------------------------
  // Strumien wynikow przed rejestrami:
  //   - translateWith(sum)  : ten sam valid/ready, nowy payload
  //   - throwWhen(warunek)  : transfer zachodzi na wejsciu, ale nie wychodzi dalej
  val filtered: Stream[SInt] = ???

  // LUKA 4 ------------------------------------------------------------------
  // Wybor rejestrow wedlug `pipe`. Zwykly scalowy `match`:
  //   Direct -> bez zmian
  //   M2S    -> m2sPipe()
  //   S2M    -> s2mPipe()
  //   Full   -> oba po kolei
  val piped: Stream[SInt] = ???

  io.output << piped
}

/** Generuje cztery warianty do porownania w Vivado:
  * `sbt "runMain bootcamp.a03_stream.FirStreamVerilog"`
  */
object FirStreamVerilog extends App {
  val coeffs = Seq(1, -2, 3, 4, 4, 3, -2, 1)
  for (pipe <- Seq(Pipe.Direct, Pipe.M2S, Pipe.S2M, Pipe.Full)) {
    SpinalConfig(targetDirectory = "rtl")
      .generateVerilog(FirStream(coeffs, decimation = 3, pipe = pipe).setDefinitionName(s"FirStream_$pipe"))
  }
}
