package newhope.bootcamp

import newhope.bootcamp.common.FirMath
import spinal.core._
import spinal.lib._

/** A2, czesc 1: ten sam FIR co w A1, ale na `Flow`.
  *
  * `Flow[T]` to para (valid, payload) bez `ready`: nadawca nie moze byc wstrzymany.
  * Dzieki temu znika caly handshake z A1, a zostaje sama arytmetyka.
  *
  * Wynik ma pojawic sie takt po probce (jeden rejestr wyjsciowy, jak w A1).
  *
  * Test: `sbt "testOnly bootcamp.a02_flow.FirFlowTest"`
  */
case class FirFlow(coeffs: Seq[Int], dataWidth: Int = 16, coeffWidth: Int = 8) extends Component {
  val outWidth = FirMath.outWidth(dataWidth, coeffWidth, coeffs.length)

  val io = new Bundle {
    val input  = slave(Flow(SInt(dataWidth bits)))
    val output = master(Flow(SInt(outWidth bits)))
  }

  // LUKA 1 ------------------------------------------------------------------
  // x[n], x[n-1], ... jako Vec o dlugosci coeffs.length.
  // W A1 pisales rejestr przesuwny recznie; biblioteka ma na to `History`:
  //   History(sygnal, dlugosc, when = kiedyPrzesuwac, init = wartoscPoResecie)
  // Element 0 to sam sygnal (bez rejestru), kolejne to jego opoznione kopie.
  // Zastanow sie, jaki warunek przesuwania zastepuje `accept` z A1.
  // Bez `init` rejestry startuja z losowa zawartoscia i test nie zgodzi sie z modelem.
  val history = History(io.input.payload, coeffs.length, when = io.input.valid, init = S(0, dataWidth bits))

  val sum = FirMath.sum(history, coeffs, coeffWidth, outWidth)

  // LUKA 2 ------------------------------------------------------------------
  // Jedna linia zamiast outValidReg / outDataReg z A1:
  //   - translateWith(x) : ten sam valid, nowy payload
  //   - stage()          : rejestr na valid i payload
  //   - <<               : podlaczenie Flow do Flow
  io.output <-< io.input.translateWith {
    sum
  }
}

/** A2, czesc 2: co sie dzieje, gdy za `Flow` stoi odbiorca, ktory umie sie zatkac.
  *
  * Wyjscie jest `Stream` (ma `ready`). FIR nie umie czekac, wiec probka, ktora
  * trafi na niegotowego odbiorce, przepada. Kolejka o glebokosci `fifoDepth`
  * wchlania krotkie zatory; `overflow` sygnalizuje kazda utracona probke.
  *
  * Test: `sbt "testOnly bootcamp.a02_flow.FirFlowBridgeTest"`
  */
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

  // LUKA 3 ------------------------------------------------------------------
  // Lancuch: wyjscie FIR (Flow) -> Stream z flaga przepelnienia -> kolejka -> io.output
  //   - flow.toStream(flagaBool) : Flow na Stream; flaga = valid && !ready
  //   - stream.queue(glebokosc)  : skrot na StreamFifo
  //io.output << fir.io.output.toStream(io.overflow).queue(fifoDepth)
  
  // instantiate FIFO component manually:
  val fifo = StreamFifo(SInt(outWidth bits), fifoDepth)
  fifo.io.push << fir.io.output.toStream(io.overflow)
  fifo.io.pop >> io.output
}
