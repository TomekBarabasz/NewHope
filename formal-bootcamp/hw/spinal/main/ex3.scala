package newhope.formal.bootcamp

import spinal.core._
import spinal.core.formal._
import spinal.lib._

case class RegStage() extends Component {
   val io = new Bundle {
      val input  =  slave Stream(UInt(8 bits))
      val output = master Stream(UInt(8 bits))
   }
   val valid = RegInit(False)
   val data  = Reg(UInt(8 bits))

   io.output.valid   := valid
   io.output.payload := data
   io.input.ready    := !valid || io.output.ready

   when(io.input.valid && io.input.ready) {
    valid := True
    data  := io.input.payload
  } elsewhen (io.output.ready) {
    valid := False
  }
}

case class Passthrough() extends Component {
  val io = new Bundle {
    val input  = slave  Stream(UInt(8 bits))
    val output = master Stream(UInt(8 bits))
  }
  io.output << io.input
}

class RegStageFormal extends Component {
  val dut = FormalDut(Passthrough())
  assumeInitial(ClockDomain.current.isResetActive)

  anyseq(dut.io.input.valid)
  anyseq(dut.io.input.payload)

  anyseq(dut.io.output.ready)

  val out = dut.io.output
  /* ręczne sprawdzanie protokołu
  when(pastValid() && past(out.valid && !out.ready)) {
    assert(stable(out.valid))                              // LUKA 1: valid nie opada
    assert(stable(out.payload))                            // LUKA 2: payload się nie zmienia
  }
  a tutaj gotowiec z biblioteki
  */
  dut.io.output.formalAssertsMaster()  //dla passthrought to działa tylko jak input spełnia protokół

  dut.io.input.formalAssumesSlave() //po dodaniu tego input spełnia protokół

}

object Ex03Run extends App {
  FormalConfig
    .withBMC(20)        // szukaj kontrprzykładu do 20 taktów od resetu
    .withCover(20)
    .withDebug          // nie kasuj katalogu wyników po sukcesie
    .doVerify(new RegStageFormal)
}
