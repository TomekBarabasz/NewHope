// ROZWIAZANIE WZORCOWE A3. Zajrzyj dopiero po wlasnej probie.
// (definicje `Pipe` i `FirStreamVerilog` sa w pliku szkieletu, tu tylko klasa)
package bootcamp.a03_stream

import bootcamp.common.FirMath
import spinal.core._
import spinal.lib._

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

  // LUKA 1
  val history = History(io.input.payload, coeffs.length, when = io.input.fire, init = S(0, dataWidth bits))

  val sum = FirMath.sum(history, coeffs, coeffWidth, outWidth)

  // LUKA 2
  val drop: Bool =
    if (decimation == 1) False
    else {
      val phase = Counter(decimation, inc = io.input.fire)
      phase.value =/= 0
    }

  // LUKA 3
  val filtered: Stream[SInt] = io.input.translateWith(sum).throwWhen(drop)

  // LUKA 4
  val piped: Stream[SInt] = pipe match {
    case Pipe.Direct => filtered
    case Pipe.M2S    => filtered.m2sPipe()
    case Pipe.S2M    => filtered.s2mPipe()
    case Pipe.Full   => filtered.s2mPipe().m2sPipe()
  }

  io.output << piped
}
