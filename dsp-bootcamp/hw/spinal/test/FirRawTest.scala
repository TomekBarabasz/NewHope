package newhope.bootcamp

import spinal.core._
import spinal.core.sim._
import spinal.lib._
import spinal.lib.sim._ //StreamDriver, StreamMonitor
import org.scalatest.funsuite.AnyFunSuite
import scala.collection.mutable
import newhope.vertebra.sim.{SimEnv, SimSeed}
import newhope.bootcamp.common.{FirModel,toSigned}

class FirRawTest extends AnyFunSuite {

  val coeffs = Seq(1, -2, 3, 4, 4, 3, -2, 1)

  // Kompilacja Verilatorem trwa, wiec robimy ja raz dla wszystkich testow.
  lazy val compiled: SimCompiled[FirRaw] = Config.sim
    .withFstWave
    .compile {
      new FirRaw(coeffs)
    }

  /** @param validProb prawdopodobienstwo, ze nadawca wystawi nowa probke w danym takcie
    * @param readyProb prawdopodobienstwo, ze odbiorca jest gotowy w danym takcie
    */
  def run(validProb: Double, readyProb: Double, seed: Int): Unit = {
    compiled.doSim(seed = seed) { dut =>
      val total    = 2000
      val rnd      = new scala.util.Random(seed)
      val model    = new FirModel(coeffs)
      val expected = mutable.Queue[BigInt]()

      var sent       = 0
      var received   = 0
      var pending    = false // probka wystawiona, ale jeszcze nieprzyjeta
      var pendingVal = 0
      var stalled    = false // w poprzednim takcie outValid && !outReady
      var stalledVal = BigInt(0)

      dut.io.inValid  #= false
      dut.io.inData   #= 0
      dut.io.outReady #= false
      dut.clockDomain.forkStimulus(period = 10)
      SimTimeout(10L * 200 * total)
      dut.clockDomain.waitSampling()

      while (received < total) {
        // --- pobudzenie na kolejny takt ---
        if (!pending) {
          if (sent < total && rnd.nextDouble() < validProb) {
            pendingVal = rnd.nextInt(1 << 16) - (1 << 15)
            pending = true
            dut.io.inData  #= pendingVal
            dut.io.inValid #= true
          } else {
            dut.io.inValid #= false
          }
        }
        dut.io.outReady #= rnd.nextDouble() < readyProb

        dut.clockDomain.waitSampling()

        // --- to, co uklad widzial na zboczu ---
        val outValid = dut.io.outValid.toBoolean
        val outReady = dut.io.outReady.toBoolean
        val outData  = toSigned(dut.io.outData.toBigInt,27)

        // Regula protokolu: wstrzymany wynik nie moze zniknac ani sie zmienic.
        if (stalled) {
          assert(outValid, "outValid opadl, zanim odbiorca przyjal wynik")
          assert(outData == stalledVal, "outData zmienilo sie podczas wstrzymania")
        }
        stalled = outValid && !outReady
        stalledVal = outData

        if (pending && dut.io.inReady.toBoolean) {
          expected.enqueue(model.push(pendingVal))
          pending = false
          sent += 1
        }

        if (outValid && outReady) {
          assert(expected.nonEmpty, "wynik na wyjsciu bez przyjetej probki")
          val ref = expected.dequeue()
          assert(outData == ref, s"wynik nr $received: uklad=$outData, model=$ref")
          received += 1
        }
      }
    }
  }

  test("odbiorca zawsze gotowy, probki bez przerw")        { run(1.0, 1.0, seed = 1) }
  test("losowe przerwy na wejsciu")                        { run(0.3, 1.0, seed = 2) }
  test("losowe wstrzymania na wyjsciu")                    { run(1.0, 0.3, seed = 3) }
  test("losowe przerwy na wejsciu i wstrzymania na wyjsciu") { run(0.5, 0.5, seed = 4) }
}

class FirRawTest2 extends AnyFunSuite {

  val coeffs = Seq(1, -2, 3, 4, 4, 3, -2, 1)

  // Kompilacja Verilatorem trwa, wiec robimy ja raz dla wszystkich testow.
  lazy val compiled: SimCompiled[FirRaw] = Config.sim
    .withFstWave
    .compile {
      new FirRaw(coeffs)
   }

   def simTest(name : String)(body: FirRaw => Unit): Unit = {
      val seed = SimSeed(name)
      test(name) {
         compiled.doSim(name, seed = seed)(body)
      }
   }

   simTest("max-speed") { dut =>
      dut.clockDomain.forkStimulus(period = 10)
      dut.io.inValid  #= false
      dut.io.outReady #= false
      dut.clockDomain.waitSampling()
      dut.io.inValid  #= true
      dut.io.outReady #= true
      
      val total = 200
      SimTimeout(10L * 200 * total)
      for (i <- 1 until 10) {
         dut.io.inData #= i
         val outData = toSigned(dut.io.outData.toBigInt,27)
         println("[" + simTime().toString + s"] inData = $i outData = $outData")
         dut.clockDomain.waitSamplingWhere(dut.io.inReady.toBoolean)
      }
      dut.io.inValid #= false
      dut.clockDomain.waitSampling(3)
   }

   simTest("slow-input") { dut =>
      dut.clockDomain.forkStimulus(period = 10)
      dut.io.inValid  #= false
      dut.io.outReady #= false
      dut.clockDomain.waitSampling()
      dut.io.outReady #= true
      
      val total = 200
      SimTimeout(10L * 200 * total)
      for (i <- 1 until 10) {
         dut.io.inValid  #= true
         dut.io.inData #= i
         val outData = toSigned(dut.io.outData.toBigInt,27)
         println("[" + simTime().toString + s"] inData = $i outData = $outData")
         dut.clockDomain.waitSamplingWhere(dut.io.inReady.toBoolean)
         dut.io.inValid #= false
         dut.clockDomain.waitSampling(simRandom.nextInt(3))
      }
      dut.io.inValid #= false
      dut.clockDomain.waitSampling(3)
   }

   simTest("slow-output") { dut =>
      val clk = dut.clockDomain
      clk.forkStimulus(period = 10)
      dut.io.inValid  #= false
      dut.io.outReady #= true
      clk.waitSampling()
      dut.io.inValid  #= true
      
      val count = 10
      val received = mutable.ArrayBuffer[Int]()
      SimTimeout(500)

      val producer = fork {
         for (i <- 1 until count+1) {
            dut.io.inValid #= true
            dut.io.inData #= i
            clk.waitSamplingWhere(dut.io.inReady.toBoolean)
         }
         dut.io.inValid #= false
      }
      val consumerSlow = true
      val consumer = fork {
        while (received.length < count) {
          if (consumerSlow) {
            dut.io.outReady #= false
            clk.waitSampling(1 + simRandom.nextInt(3))
          }
          dut.io.outReady #= true
          clk.waitSamplingWhere(dut.io.outValid.toBoolean)
          received += dut.io.outData.toInt
          println("[" + simTime().toString + "] Consumer received: " + received.last)
          dut.io.outReady #= false
        }
      }

      producer.join()
      consumer.join()

      clk.waitSampling(3)
   }
}

case class FirRawWrapper(coeffs: Seq[Int], dataWidth: Int = 16, coeffWidth: Int = 8) extends Component {
  val dut = FirRaw(coeffs, dataWidth, coeffWidth)
  val io = new Bundle {
    val input   = slave Stream(SInt(dataWidth bits))
    val outData = out(cloneOf(dut.io.outData))
    val outReady = in(cloneOf(dut.io.outReady))
    val outValid = out(cloneOf(dut.io.outValid))
  }
  dut.io.inValid := io.input.valid
  dut.io.inData  := io.input.payload
  io.input.ready := dut.io.inReady

  io.outData  := dut.io.outData
  io.outValid := dut.io.outValid
  dut.io.outReady := io.outReady
}

class FirRawTestStreamWrapper extends AnyFunSuite {

  val coeffs = Seq(1, -2, 3, 4, 4, 3, -2, 1)

  // Kompilacja Verilatorem trwa, wiec robimy ja raz dla wszystkich testow.
  lazy val compiled: SimCompiled[FirRawWrapper] = Config.sim
    .withFstWave
    .compile {
      new FirRawWrapper(coeffs)
    }

   def toSigned(v: BigInt, width: Int): BigInt = if (v.testBit(width - 1)) v - (BigInt(1) << width) else v

   test("simple") {
   compiled.doSim(seed = 5) { dut =>
      dut.clockDomain.forkStimulus(period = 10)
      
      val total = 200
      SimTimeout(10L * 200 * total)
      
      dut.io.outReady #= true
      
      val values = (1 until 10).iterator
      StreamDriver(dut.io.input, dut.clockDomain) { p =>
         if (values.hasNext) { p #= values.next(); true } else false
      }
      var sent = 0
      StreamMonitor(dut.io.input, dut.clockDomain) { p => sent += 1 }
      
      dut.clockDomain.waitSamplingWhere(sent == 9)

      dut.clockDomain.waitSampling(3)
   }
  }
}