package newhope.bootcamp

import org.scalatest.funsuite.AnyFunSuite
import spinal.core._
import spinal.core.sim._

class PulseCounterTest extends AnyFunSuite {

  test("liczy tylko przy enable i zeruje sie przy clear") {
    val width = 4
    SimConfig.withFstWave.compile(PulseCounter(width)).doSim(seed = 1) { dut =>
      dut.io.enable #= false
      dut.io.clear  #= false
      dut.clockDomain.forkStimulus(period = 10)
      dut.clockDomain.waitSampling()

      val rnd   = new scala.util.Random(1)
      var model = 0
      for (_ <- 0 until 500) {
        val en  = rnd.nextBoolean()
        val clr = rnd.nextInt(20) == 0
        dut.io.enable #= en
        dut.io.clear  #= clr
        dut.clockDomain.waitSampling()

        // Po waitSampling() czytamy wartosci sprzed zbocza,
        // czyli stan rejestru przed uwzglednieniem biezacych en/clr.
        assert(dut.io.value.toInt == model, s"licznik=${dut.io.value.toInt}, model=$model")
        assert(dut.io.overflow.toBoolean == (en && model == (1 << width) - 1))

        model = if (clr) 0 else if (en) (model + 1) & ((1 << width) - 1) else model
      }
    }
  }
}
