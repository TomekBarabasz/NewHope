package newhope.bootcamp

import spinal.core._
import spinal.lib._

/** A1: filtr FIR na golych sygnalach, bez Flow i Stream.
  *
  * y[n] = suma po k z coeffs(k) * x[n-k], wynik w pelnej precyzji.
  *
  * Interfejs to reczny handshake valid/ready po obu stronach:
  *   - probka jest przyjeta w takcie, w ktorym inValid && inReady,
  *   - wynik jest odebrany w takcie, w ktorym outValid && outReady,
  *   - dopoki outValid && !outReady, outValid i outData nie moga sie zmienic.
  *
  * Uklad ma jeden rejestr wyjsciowy: wynik pojawia sie takt po przyjeciu probki.
  *
  * Uzupelnij cztery luki oznaczone `???`. Test: `sbt "testOnly bootcamp.a01_raw.FirRawTest"`.
  */

object MyHistory {
   def apply[T <: Data](input: T, length: Int, when: Bool = null, init: T = null) : Vec[T] = {
      def delay(x: T): T =
         if (when != null) RegNextWhen(x, when, init = init)
         else              RegNext(x, init = init)

      val x0 = cloneOf(input); 
      x0 := input
      Vec(List.iterate(x0, length)(delay))
   }
}

case class FirRaw(coeffs: Seq[Int], dataWidth: Int = 16, coeffWidth: Int = 8) extends Component {
  // Szerokosc, w ktorej suma N iloczynow na pewno sie miesci.
  val outWidth = dataWidth + coeffWidth + log2Up(coeffs.length)

  val io = new Bundle {
    val inValid  = in  Bool()
    val inReady  = out Bool()
    val inData   = in  SInt (dataWidth bits)
    val outValid = out Bool()
    val outReady = in  Bool()
    val outData  = out SInt (outWidth bits)
  }

  val accepInput = io.inValid && io.inReady

  // LUKA 1 ------------------------------------------------------------------
  // Rejestry z poprzednimi probkami: history(0) = x[n-1], history(1) = x[n-2], ...
  // Potrzeba ich coeffs.length - 1, bo x[n] to biezace io.inData.
  // Podpowiedz: Vec.fill(ile)(Reg(typ) init 0)
  
  val history = MyHistory(io.inData, coeffs.length, when = accepInput, init = S(0, dataWidth bits))
  /* ręcznie jak w VHDL
  val regs = Vec.fill(coeffs.length-1)(Reg(SInt(dataWidth bits)) init 0)
  when(io.inValid && io.inReady) {
   regs(0) := io.inData
   for (i <- 1 until regs.length) regs(i) := regs (i-1)
  }
  val history = io.inData +: regs
  */
  val products = history.zip(coeffs).map { case (h,c) => 
      (h * S(c,coeffWidth bits)).resize(outWidth bits) 
  }
  val sum: SInt = products.reduceBalancedTree(_+_)

  // Rejestr wyjsciowy i jego flaga zajetosci.
  val outValidReg = RegInit(False)
  val outDataReg  = Reg(SInt(outWidth bits)) init 0

  // LUKA 3 ------------------------------------------------------------------
  // Handshake. Dwa pytania do rozstrzygniecia:
  //   a) kiedy mozemy przyjac nowa probke? (rejestr wyjsciowy jest pusty
  //      ALBO wlasnie w tym takcie zostanie oprozniony)
  //   b) co ma trafic do outValidReg i w ktorych taktach wolno go zmienic?
  io.inReady := !outValidReg || io.outReady

  // LUKA 4 ------------------------------------------------------------------
  // W takcie przyjecia probki (i tylko wtedy):
  //   - zapisz sum do outDataReg,
  //   - przesun historie: history(0) dostaje io.inData, history(i) dostaje history(i-1).
  // Podpowiedz: when(warunek) { ... } oraz zwykla petla for po indeksach.
  when (accepInput) {
      outDataReg := sum
  }

  when (io.inReady) {
      outValidReg := io.inValid
  }

  io.outValid := outValidReg
  io.outData  := outDataReg
}
