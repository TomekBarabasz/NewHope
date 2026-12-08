package newhope.bootcamp

import newhope.vertebra.sim.{SimEnv, SimSeed}
import newhope.bootcamp.common.{FirModel,toSigned}
import org.scalatest.funsuite.AnyFunSuite
import spinal.core._
import spinal.core.sim._
import spinal.lib.sim._

/** Od tego etapu test sklada sie z gotowych klockow spinal.lib.sim:
  *   StreamDriver          - wystawia probki z losowymi przerwami
  *   StreamReadyRandomizer - losowo wstrzymuje odbiorce
  *   StreamMonitor         - wola funkcje przy kazdym transferze
  *   ScoreboardInOrder     - porownuje kolejke wzorcowa z kolejka z ukladu
  * Ten sam szkielet bedzie testowal kazdy kolejny blok ze Stream na brzegach.
  */
class FirStreamTest extends AnyFunSuite {

  val coeffs = Seq(1, -2, 3, 4, 4, 3, -2, 1)

  def run(decimation: Int, pipe: Pipe, seed: Int = 42): Unit = {
    SimConfig.withFstWave.compile(FirStream(coeffs, decimation, pipe)).doSim(seed = seed) { dut =>
      val total      = 3000
      val expected   = (total + decimation - 1) / decimation
      val rnd        = new scala.util.Random(seed)
      val model      = new FirModel(coeffs)
      val scoreboard = ScoreboardInOrder[BigInt]()
      var sent       = 0
      var received   = 0

      dut.clockDomain.forkStimulus(period = 10)
      SimTimeout(10L * 100 * total)

      StreamDriver(dut.io.input, dut.clockDomain) { payload =>
        if (sent < total) {
          val x = rnd.nextInt(1 << 16) - (1 << 15)
          payload #= x
          val y = model.push(x)
          if (sent % decimation == 0) scoreboard.pushRef(y) // model tez decymuje
          sent += 1
          true
        } else {
          false
        }
      }

      StreamReadyRandomizer(dut.io.output, dut.clockDomain)

      StreamMonitor(dut.io.output, dut.clockDomain) { payload =>
        scoreboard.pushDut(payload.toBigInt)
        received += 1
      }

      dut.clockDomain.waitSamplingWhere(received == expected)
      dut.clockDomain.waitSampling(20)
      assert(received == expected, "uklad wyslal wiecej wynikow, niz powinien")
      scoreboard.checkEmptyness()
    }
  }

  for (pipe <- Seq(Pipe.Direct, Pipe.M2S, Pipe.S2M, Pipe.Full)) {
    test(s"bez decymacji, rejestry: $pipe")   { run(decimation = 1, pipe) }
    test(s"decymacja przez 3, rejestry: $pipe") { run(decimation = 3, pipe) }
  }
}
