package newhope.bootcamp.common

import spinal.core._
import spinal.lib._

/** Arytmetyka FIR wyciagnieta z A1, zeby kolejne etapy skupialy sie na Flow i Stream.
  * W A7 zastapi ja generyczne `Dot` z klasa typow `Arith`.
  */
object FirMath {

  /** Szerokosc, w ktorej suma `taps` iloczynow na pewno sie miesci. */
  def outWidth(dataWidth: Int, coeffWidth: Int, taps: Int): Int =
    dataWidth + coeffWidth + log2Up(taps)

  /** Suma taps(k) * coeffs(k) w pelnej precyzji, jako zbalansowane drzewo sumatorow. */
  def sum(taps: scala.collection.Seq[SInt], coeffs: Seq[Int], coeffWidth: Int, outWidth: Int): SInt =
    taps
      .zip(coeffs)
      .map { case (x, c) => (x * S(c, coeffWidth bits)).resize(outWidth bits) }
      .reduceBalancedTree(_ + _)
}

object toSigned {
   def apply(v: BigInt, width: Int): BigInt = if (v.testBit(width - 1)) v - (BigInt(1) << width) else v
}
