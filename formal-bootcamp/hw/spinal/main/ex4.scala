package newhope.formal.bootcamp

import spinal.core._
import spinal.core.formal._
import spinal.lib._

case class Timeout(limit: Int = 200) extends Component {
  val io = new Bundle {
    val kick      = in  Bool()
    val expired   = out Bool()
    val remaining = out UInt(8 bits)
  }
  val cnt     = Reg(UInt(8 bits)) init 0
  val expired = RegInit(False)
  when(io.kick) {
    cnt     := 0
    expired := False
  } otherwise {
    // incorrect
    cnt := cnt + 1
    when(cnt === limit) { expired := True }
    // correct
    //when(cnt === limit) { expired := True } otherwise { cnt := cnt + 1}
  }
  io.expired   := expired
  io.remaining := U(limit, 8 bits) - cnt
}

class TimeoutFormal extends Component {
  val dut = FormalDut(Timeout())
  assumeInitial(ClockDomain.current.isResetActive)
  anyseq(dut.io.kick)

  assert(dut.io.remaining <= 200)
  cover(dut.io.expired)                              // LUKA 1: układ kiedykolwiek zgłasza expired

  /* krok 6: "master kopie co najmniej raz na 100 taktów"
   * Przywróć błąd i odkomentuj licznik idle z założeniem. 
   * BMC(250) przechodzi, błąd zniknął. 
   * Cover pokazuje dlaczego: expired jest teraz nieosiągalne. 
   * Założenie jest zgodne ze specyfikacją systemu, ale sprawiło, że połowa modułu nie jest sprawdzana.
   */
  val idle = Reg(UInt(8 bits)) init 0
  when(dut.io.kick) { idle := 0 } otherwise { idle := idle + 1 }
  assume(idle < 100)
}

object Ex04Run extends App {
  FormalConfig
    .withBMC(250)    // ilość taktów musi być > timeout czyli > 200 żeby coś znalazł
    .withCover(250)  // expired dopiero po timeout czyli > 200 taktów
    //.withProve(20)
    .withDebug          // nie kasuj katalogu wyników po sukcesie
    .doVerify(new TimeoutFormal)
}