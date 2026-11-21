package newhope.bootcamp.common

/** Model referencyjny filtra FIR w czystej Scali (bez sprzetu).
  *
  * y[n] = suma po k z coeffs(k) * x[n-k], pelna precyzja, probki sprzed startu = 0.
  */
class FirModel(coeffs: Seq[Int]) {
  private var history = Vector.fill(coeffs.length)(BigInt(0))

  /** Podaje kolejna probke, zwraca odpowiadajaca jej wartosc wyjsciowa. */
  def push(x: Int): BigInt = {
    history = BigInt(x) +: history.init
    history.zip(coeffs).map { case (h, c) => h * c }.sum
  }
}
