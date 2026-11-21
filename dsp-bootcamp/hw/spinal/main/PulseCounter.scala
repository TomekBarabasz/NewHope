package newhope.bootcamp

import spinal.core._
import spinal.lib.Counter

/** A0: gotowy przykład do sprawdzenia środowiska. Tu nie ma luk.
  *
  * Licznik, który rośnie o 1 w każdym takcie z `enable` i zeruje się przy `clear`.
  */
case class PulseCounter(width: Int) extends Component {
  val io = new Bundle {
    val enable   = in  Bool()
    val clear    = in  Bool()
    val value    = out UInt (width bits)
    val overflow = out Bool()
  }

  val counter = Counter(width bits) init 0

  when(io.clear) {
    counter.clear()
  } elsewhen (io.enable) {
    counter.increment()
  }

  io.value    := counter.value
  io.overflow := io.enable && counter.willOverflow
}

/**sbt "runMain bootcamp.a00_env.PulseCounterVerilog */
object PulseCounterVerilog extends App {
 val size = args.headOption.flatMap(_.toIntOption).getOrElse(8)
  SpinalConfig(
    targetDirectory              = "hw/gen/verilog",
    defaultClockDomainFrequency  = FixedFrequency(100 MHz),
    defaultConfigForClockDomains = ClockDomainConfig(resetKind = BOOT),
    anonymSignalUniqueness       = true
  ).generateVerilog(PulseCounter(size))
}
