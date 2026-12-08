// ROZWIAZANIE WZORCOWE A2. Zajrzyj dopiero po wlasnej probie.
package bootcamp.a02_flow

import bootcamp.common.FirMath
import spinal.core._
import spinal.lib._

case class FirFlow(coeffs: Seq[Int], dataWidth: Int = 16, coeffWidth: Int = 8) extends Component {
  val outWidth = FirMath.outWidth(dataWidth, coeffWidth, coeffs.length)

  val io = new Bundle {
    val input  = slave(Flow(SInt(dataWidth bits)))
    val output = master(Flow(SInt(outWidth bits)))
  }

  // LUKA 1: bez ready kazda wazna probka jest przyjeta, wiec accept = valid
  val history = History(io.input.payload, coeffs.length, when = io.input.valid, init = S(0, dataWidth bits))

  val sum = FirMath.sum(history, coeffs, coeffWidth, outWidth)

  // LUKA 2
  io.output << io.input.translateWith(sum).stage()
}

case class FirFlowBridge(coeffs: Seq[Int], fifoDepth: Int, dataWidth: Int = 16, coeffWidth: Int = 8)
    extends Component {
  val outWidth = FirMath.outWidth(dataWidth, coeffWidth, coeffs.length)

  val io = new Bundle {
    val input    = slave(Flow(SInt(dataWidth bits)))
    val output   = master(Stream(SInt(outWidth bits)))
    val overflow = out Bool()
  }

  val fir = FirFlow(coeffs, dataWidth, coeffWidth)
  fir.io.input << io.input

  // LUKA 3
  io.output << fir.io.output.toStream(io.overflow).queue(fifoDepth)
}
