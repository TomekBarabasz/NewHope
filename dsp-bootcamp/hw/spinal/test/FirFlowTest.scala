package newhope.bootcamp

import newhope.vertebra.sim.{SimEnv, SimSeed}
import newhope.bootcamp.common.{FirModel,toSigned}
import org.scalatest.funsuite.AnyFunSuite
import spinal.core._
import spinal.core.sim._
import spinal.lib.sim._

class FirFlowTest extends AnyFunSuite {

  val coeffs = Seq(1, -2, 3, 4, 4, 3, -2, 1)

  lazy val compiled: SimCompiled[FirFlow] = Config.sim
    .withFstWave
    .compile {
      new FirFlow(coeffs)
   }

   def simTest(name : String)(body: FirFlow => Unit): Unit = {
      val seed = SimSeed(name)
      test(name) {
         compiled.doSim(name, seed = seed)(body)
      }
   }

   simTest("driver+monitor") { dut =>
      SimTimeout(10000)
      val clk = dut.clockDomain
      val scoreboard = ScoreboardInOrder[BigInt]()
      val model      = new FirModel(coeffs)

      FlowDriver(dut.io.input, clk) { payload =>
         val x = simRandom.nextInt(1 << 16) - (1 << 15)
         dut.io.input.payload #= x
         true
      }
      FlowMonitor(dut.io.input, dut.clockDomain) { payload =>
         scoreboard.pushRef(model.push(payload.toInt))
      }
      FlowMonitor(dut.io.output, dut.clockDomain) { payload =>
        scoreboard.pushDut(toSigned(payload.toBigInt, dut.outWidth))
      }
      clk.forkStimulus(period = 10)
      dut.clockDomain.waitActiveEdgeWhere(scoreboard.matches == 100)
   }

   simTest("slow-input") { dut =>
      SimTimeout(10000)
      val clk = dut.clockDomain
      val scoreboard = ScoreboardInOrder[BigInt]()
      val model      = new FirModel(coeffs)
      val count = 100

      FlowDriver(dut.io.input, clk) { payload =>
         if (simRandom.nextFloat() < 0.5) { 
            val x = simRandom.nextInt(1 << 16) - (1 << 15)
            dut.io.input.payload #= x
            true
         } else {
            false
         }
      }
      FlowMonitor(dut.io.input, dut.clockDomain) { payload =>
         scoreboard.pushRef(model.push(payload.toInt))
      }
      FlowMonitor(dut.io.output, dut.clockDomain) { payload =>
        scoreboard.pushDut(toSigned(payload.toBigInt, dut.outWidth))
      }
      clk.forkStimulus(period = 10)
      dut.clockDomain.waitActiveEdgeWhere(scoreboard.matches == 100)
   }


  def run(validProb: Double, seed: Int): Unit = {
    compiled.doSim(seed = seed) { dut =>
      val rnd        = new scala.util.Random(seed)
      val model      = new FirModel(coeffs)
      val scoreboard = ScoreboardInOrder[BigInt]()

      dut.io.input.valid #= false
      dut.clockDomain.forkStimulus(period = 10)

      // FlowMonitor wola funkcje w kazdym takcie, w ktorym valid = 1.
      FlowMonitor(dut.io.output, dut.clockDomain) { payload =>
        scoreboard.pushDut(toSigned(payload.toBigInt, dut.outWidth))
      }

      dut.clockDomain.waitSampling()
      for (_ <- 0 until 3000) {
        val valid = rnd.nextDouble() < validProb
        dut.io.input.valid #= valid
        if (valid) {
          val x = rnd.nextInt(1 << 16) - (1 << 15)
          dut.io.input.payload #= x
          scoreboard.pushRef(model.push(x))
        } else {
          // Smieci na payload, gdy valid = 0: uklad nie moze na nie reagowac.
          dut.io.input.payload.randomize()
        }
        dut.clockDomain.waitSampling()
      }
      dut.io.input.valid #= false
      dut.clockDomain.waitSampling(10)
      scoreboard.checkEmptyness()
    }
  }

  test("probki bez przerw")        { run(1.0, seed = 1) }
  test("losowe przerwy na wejsciu") { run(0.4, seed = 2) }
}

class FirFlowBridgeTest extends AnyFunSuite {

  val coeffs    = Seq(1, -2, 3, 4, 4, 3, -2, 1)
  val fifoDepth = 16

  lazy val compiled = SimConfig.withFstWave.compile(FirFlowBridge(coeffs, fifoDepth))

  /** Zwraca (wyslane, odebrane, utracone). */
  def run(validProb: Double, readyProb: Double, seed: Int): (Int, Int, Int) = {
    var sent, received, lost = 0
    compiled.doSim(seed = seed) { dut =>
      val rnd = new scala.util.Random(seed)

      dut.io.input.valid  #= false
      dut.io.output.ready #= false
      dut.clockDomain.forkStimulus(period = 10)
      dut.clockDomain.waitSampling()

      def step(valid: Boolean, ready: Boolean): Unit = {
        dut.io.input.valid #= valid
        if (valid) {
          dut.io.input.payload #= rnd.nextInt(1 << 16) - (1 << 15)
          sent += 1
        }
        dut.io.output.ready #= ready
        dut.clockDomain.waitSampling()
        if (dut.io.overflow.toBoolean) lost += 1
        if (dut.io.output.valid.toBoolean && dut.io.output.ready.toBoolean) received += 1
      }

      for (_ <- 0 until 5000) step(rnd.nextDouble() < validProb, rnd.nextDouble() < readyProb)
      // Oproznienie kolejki.
      for (_ <- 0 until fifoDepth + 10) step(valid = false, ready = true)
    }
    (sent, received, lost)
  }

  test("odbiorca zawsze gotowy: nic nie ginie") {
    val (sent, received, lost) = run(validProb = 0.8, readyProb = 1.0, seed = 1)
    assert(lost == 0)
    assert(received == sent)
  }

  test("odbiorca szybszy niz nadawca: kolejka wchlania zatory") {
    val (sent, received, lost) = run(validProb = 0.2, readyProb = 0.7, seed = 2)
    assert(lost == 0, "przy tych proporcjach kolejka 16 powinna wystarczyc")
    assert(received == sent)
  }

  test("odbiorca wolniejszy niz nadawca: probki gina, ale kazda strata jest zgloszona") {
    val (sent, received, lost) = run(validProb = 0.8, readyProb = 0.3, seed = 3)
    assert(lost > 0, "tu kolejka musi sie przepelnic")
    assert(received + lost == sent, s"wyslane=$sent odebrane=$received utracone=$lost")
  }
}
