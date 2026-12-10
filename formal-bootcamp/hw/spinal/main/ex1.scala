package newhope.formal.bootcamp

import spinal.core._
import spinal.core.formal._
import spinal.lib._

case class LoadCounter(max: Int = 9) extends Component {
  val io = new Bundle {
    val en        = in  Bool()
    val load      = in  Bool()
    val loadValue = in  UInt(4 bits)
    val value     = out UInt(4 bits)
    val wrap      = out Bool()
  }
  val cnt = Reg(UInt(4 bits)) init 0
  io.wrap := False
  
  when(io.load) {
    cnt := io.loadValue
  } elsewhen (io.en) {
    when(cnt === max) {
      cnt := 0
      io.wrap := True
    } otherwise {
      cnt := cnt + 1
    }
  }

  io.value := cnt
}

class LoadCounterFormal extends Component {
  val dut = FormalDut(LoadCounter())                 // DUT; harness może czytać jego sygnały wewnętrzne
  assumeInitial(ClockDomain.current.isResetActive)   // każdy przebieg zaczyna się od resetu

  anyseq(dut.io.en)
  anyseq(dut.io.load)
  anyseq(dut.io.loadValue)

  assert(dut.io.value <= 9)

  assume(dut.io.loadValue <=9)                          //LUKA 1: kontrakt na wejście, po którym krok 1 przechodzi
  when(dut.io.wrap) { assert(dut.io.value === 9) }      // LUKA 2: wrap tylko wtedy, gdy value === 9
  when(dut.io.wrap) { assert(dut.io.en && !dut.io.load) } // LUKA 3: wrap tylko przy en i bez load
  when(dut.io.en && !dut.io.load && dut.io.value === 9) {
      assert(dut.io.wrap)
  }
  // past && pastValid
  when(pastValid() && past(dut.io.load)) {
     assert(dut.io.value === past(dut.io.loadValue))
  }
  when(pastValid()) {
      when(past(dut.io.en) && !past(dut.io.load) && past(dut.io.value) =/= 9) {
         assert(dut.io.value === past(dut.io.value) + 1)
      }
      when(past(dut.io.en) && !past(dut.io.load) && past(dut.io.value) === 9) {
         assert(dut.io.value === 0)
      }
      when(!past(dut.io.en) && !past(dut.io.load)) {
         assert(dut.io.value === past(dut.io.value))
      }
      when(!past(dut.io.en) && !past(dut.io.load)) {
         assert(stable(dut.io.value))
      }
      when(past(dut.io.wrap)) {
         assert(dut.io.value === 0)
         assert(!dut.io.wrap)
      }
  }

  cover(dut.io.wrap)
}

object Ex01Run extends App {
  FormalConfig
    .withBMC(20)        // szukaj kontrprzykładu do 20 taktów od resetu
    //.withProve(20)
    .withCover(20)
    .withDebug          // nie kasuj katalogu wyników po sukcesie
    .doVerify(new LoadCounterFormal)
}