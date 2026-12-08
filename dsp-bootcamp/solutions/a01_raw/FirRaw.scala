// ROZWIAZANIE WZORCOWE A1. Zajrzyj dopiero po wlasnej probie.
// Ten katalog lezy poza src/, wiec sbt go nie kompiluje.
package bootcamp.a01_raw

import spinal.core._

case class FirRaw(coeffs: Seq[Int], dataWidth: Int = 16, coeffWidth: Int = 8) extends Component {
  val outWidth = dataWidth + coeffWidth + log2Up(coeffs.length)

  val io = new Bundle {
    val inValid  = in  Bool()
    val inReady  = out Bool()
    val inData   = in  SInt (dataWidth bits)
    val outValid = out Bool()
    val outReady = in  Bool()
    val outData  = out SInt (outWidth bits)
  }

  // LUKA 1: x[n-1] .. x[n-(N-1)]
  val history = Vec.fill(coeffs.length - 1)(Reg(SInt(dataWidth bits)) init 0)

  // LUKA 2: taps(k) = x[n-k]
  val taps     = io.inData +: history
  val products = taps.zip(coeffs).map { case (x, c) => x * S(c, coeffWidth bits) }
  val sum      = products.map(_.resize(outWidth bits)).reduce(_ + _)

  // LUKA 3: handshake z jednym rejestrem wyjsciowym
  val outValidReg = RegInit(False)
  val outDataReg  = Reg(SInt(outWidth bits)) init 0
  val accept      = io.inValid && io.inReady

  io.inReady  := !outValidReg || io.outReady
  io.outValid := outValidReg
  io.outData  := outDataReg

  when(io.inReady) {
    outValidReg := io.inValid
  }

  // LUKA 4: stan zmienia sie tylko przy przyjeciu probki
  when(accept) {
    outDataReg := sum
    history(0) := io.inData
    for (i <- 1 until history.length) history(i) := history(i - 1)
  }
}
