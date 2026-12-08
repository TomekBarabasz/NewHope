import math

fs = 75e6 / 4672
fc = 30.0
nTerms = 3
dataWidth = 18
G = 8
accWidth  = dataWidth + 3 + G

"""
Zachlanne przyblizenie k sumą +-2^-s (signed power of two).
  def spt(k: Double, nTerms: Int, maxShift: Int): Seq[(Int, Int)] = {
    val terms = ArrayBuffer[(Int, Int)]()
    var r     = k
    var done  = false
    while (!done && r != 0.0 && terms.size < nTerms) {
      val sign = if (r > 0) 1 else -1
      val e    = -math.log(math.abs(r)) / math.log(2.0)
      val s = Seq(math.floor(e), math.ceil(e))
        .map(_.toInt.max(1).min(maxShift))
        .minBy(s => math.abs(math.abs(r) - math.pow(2.0, -s)))
      val next = r - sign * math.pow(2.0, -s)
      if (math.abs(next) < math.abs(r)) { 
        terms += ((sign, s)); r = next 
        }
      else done = true
    }
"""

def spt(k, nTerms, maxShift):
    terms = []
    r = k
    while (r !=0.0 and len(terms) < nTerms):
        print(f"{r=}")
        sign = 1 if r > 0 else -1
        e = -math.log2(math.fabs(r))
        S = [math.floor(e), math.ceil(e)]
        S = [max(1, min(s, maxShift)) for s in S]
        D  =[math.fabs( math.fabs(r) - math.pow(2.0, -s) ) for s in S]
        s = S[0] if D[0] < D[1] else S[1]
        next = r - sign * math.pow(2.0, -s)
        print(f"{S=} {D=} {s=} {next=}")
        if math.fabs(next) < math.fabs(r):
            terms.append( (sign,s))
            r = next
        else:
            break

    return terms

k  = 2 * math.pi * fc / fs
terms = spt(k, nTerms, accWidth - 1)

#kHw   = terms.map { case (sg, s) => sg * math.pow(2.0, -s) }.sum
#fcHw  = kHw * fs / (2 * math.Pi)
