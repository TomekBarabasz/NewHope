package newhope.formal.bootcamp

import spinal.core._
import spinal.core.formal._

class LimitedCounter extends Component {
   val inc = in Bool()
   val value = Reg(UInt(4 bits)) init(2)
   when(value < 10 && inc) {
      value := value + 1
   }
}

object LimitedCounterFormalRun extends App {
   FormalConfig.withBMC(15).doVerify(new Component {
      val dut = FormalDut(new LimitedCounter)
      
      assumeInitial(ClockDomain.current.isResetActive)
      assert(dut.value >= 2)
      assert(dut.value <= 10)

      when(pastValid()) {
         when( past(dut.inc) )  {
            when(past(dut.value) =/= 10) {
               assert(dut.value === past(dut.value) + 1)      
            } otherwise {
               assert(dut.value === past(dut.value))
            }
         } otherwise {
            assert(dut.value === past(dut.value))
         }
      }
      anyseq(dut.inc)
   })
}