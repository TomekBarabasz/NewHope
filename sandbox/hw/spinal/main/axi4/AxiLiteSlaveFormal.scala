package newhope.sandbox

import spinal.core._
import spinal.core.formal._
import spinal.lib._
import spinal.lib.bus.amba4.axilite._

/** Harness formalny dla dowolnego slave'a AXI4-Lite.
  *
  * Nie ma tu żadnych bodźców. Sygnały mastera są wolne (anyseq), więc solver
  * może w każdym takcie wybrać dowolną wartość. Zawęża je tylko faxil_slave
  * przez `assume` (np. "valid nie znika przed ready"). Na sygnałach slave'a
  * faxil_slave robi `assert`, więc każde naruszenie protokołu przez DUT
  * kończy się kontrprzykładem.
  *
  * Użycie: new AxiLiteSlaveFormal(MojSlave())(_.io.bus)
  */
class AxiLiteSlaveFormal_faxil[T <: Component](dutGen: => AxiLiteSlave) extends Component {
  val dut = FormalDut(dutGen)
  val bus = dut.io.bus
  val reset = ClockDomain.current.isResetActive

  // Start z aktywnym resetem. Później reset jest wolnym wejściem,
  // więc solver sprawdzi też reset w środku transakcji.
  assumeInitial(reset)

  // Strona mastera: dowolne wartości w każdym takcie
  anyseq(bus.aw.valid); anyseq(bus.aw.payload)
  anyseq(bus.w.valid);  anyseq(bus.w.payload)
  anyseq(bus.b.ready)
  anyseq(bus.ar.valid); anyseq(bus.ar.payload)
  anyseq(bus.r.ready)

  // Plik właściwości podłączony równolegle do szyny
  val props = new FaxilSlave(bus.config.addressWidth, bus.config.dataWidth)
  props.io.i_axi_awvalid := bus.aw.valid
  props.io.i_axi_awready := bus.aw.ready
  props.io.i_axi_awaddr  := bus.aw.addr.asBits
  props.io.i_axi_awprot  := bus.aw.prot

  props.io.i_axi_wvalid  := bus.w.valid
  props.io.i_axi_wready  := bus.w.ready
  props.io.i_axi_wdata   := bus.w.data
  props.io.i_axi_wstrb   := bus.w.strb

  props.io.i_axi_bvalid  := bus.b.valid
  props.io.i_axi_bready  := bus.b.ready
  props.io.i_axi_bresp   := bus.b.resp

  props.io.i_axi_arvalid := bus.ar.valid
  props.io.i_axi_arready := bus.ar.ready
  props.io.i_axi_araddr  := bus.ar.addr.asBits
  props.io.i_axi_arprot  := bus.ar.prot

  props.io.i_axi_rvalid  := bus.r.valid
  props.io.i_axi_rready  := bus.r.ready
  props.io.i_axi_rdata   := bus.r.data
  props.io.i_axi_rresp   := bus.r.resp

  // --- Niezmienniki do indukcji (tryb prove) ---
  // Wiążą liczniki faxil_slave ze stanem DUT. Te poniżej pasują do slave'a,
  // który przyjmuje najwyżej jedną transakcję zapisu i jedną odczytu naraz
  // (tak działa RefAxiLiteSlave). Dla twojego slave'a napisz własne:
  // "ile transakcji jest w toku" musi wynikać z jego rejestrów.

  // .pull() automatycznie wyprowadza sygnał przez hierarchię, tworząc porty w DUT, 
  // więc wrapper może go legalnie czytać.

  // tylko dla opcji prove

  when(!reset) {
    assert(props.io.f_axi_awr_outstanding === dut.fAwrOutstanding.pull().resized)
    assert(props.io.f_axi_wr_outstanding  === dut.fWrOutstanding.pull().resized)
    assert(props.io.f_axi_rd_outstanding  === dut.fRdOutstanding.pull().resized)
  }
}

// =====================================================================
// Checker kanału zapisu AXI4-Lite (strona slave) - bez zmian.
// assume  = ograniczenia na mastera (wejścia DUT)
// assert  = wymagania wobec slave'a (wyjścia DUT)
// =====================================================================
case class AxiLite4WriteChecker(axi: AxiLite4,
                                maxOutstanding: Int = 1,
                                maxLatency: Int = 8) extends Area {
  import axi.{aw, w, b}

  val reset      = ClockDomain.current.isResetActive
  val active     = !reset
  val pastActive = RegNext(active) init(False)
  val stepValid  = active && pastActive // bezpieczne użycie past()

  // KROK 1: handshake VALID/READY
  when(reset) {
    assume(!aw.valid)
    assume(!w.valid)
  }
  when(stepValid && past(aw.valid && !aw.ready)) {
    assume(aw.valid)
    assume(stable(aw.payload))
  }
  when(stepValid && past(w.valid && !w.ready)) {
    assume(w.valid)
    assume(stable(w.payload))
  }
  when(reset)(assert(!b.valid))
  when(stepValid && past(b.valid && !b.ready)) {
    assert(b.valid)
    assert(stable(b.payload))
  }

  // KROK 2: przyczynowość - B dopiero po zakończonych AW i W
  val cntWidth  = log2Up(maxOutstanding + 2)
  val awPending = Reg(UInt(cntWidth bits)) init(0)
  val wPending  = Reg(UInt(cntWidth bits)) init(0)
  awPending := awPending + U(aw.fire) - U(b.fire)
  wPending  := wPending  + U(w.fire)  - U(b.fire)

  when(active) {
    when(b.valid) {
      assert(awPending =/= 0)
      assert(wPending =/= 0)
    }
    assert(awPending <= maxOutstanding)
    assert(wPending  <= maxOutstanding)
  }

  // KROK 3: cover
  val bCount = Reg(UInt(3 bits)) init(0)
  when(b.fire && bCount =/= 7)(bCount := bCount + 1)

  cover(b.fire)
  cover(bCount === 2)
  cover(b.valid && !b.ready)
  cover(aw.valid && !w.valid)
  cover(w.valid && !aw.valid)

  // KROK 4: ograniczona latencja odpowiedzi B
  val waiting = awPending =/= 0 && wPending =/= 0 && !b.valid
  val waitCnt = Reg(UInt(log2Up(maxLatency + 1) bits)) init(0)
  when(waiting)(waitCnt := waitCnt + 1) otherwise (waitCnt := 0)
  when(active)(assert(waitCnt < maxLatency))
}

// =====================================================================
// Checker kanału odczytu AXI4-Lite (strona slave).
// Ta sama struktura co przy zapisie, tylko prościej: jeden kanał
// adresowy (AR) i jeden kanał odpowiedzi (R), który niesie też dane.
// =====================================================================
case class AxiLite4ReadChecker(axi: AxiLite4,
                               maxOutstanding: Int = 1,
                               maxLatency: Int = 8) extends Area {
  import axi.{ar, r}

  val reset      = ClockDomain.current.isResetActive
  val active     = !reset
  val pastActive = RegNext(active) init(False)
  val stepValid  = active && pastActive

  // -------------------------------------------------------------------
  // KROK R1: handshake VALID/READY
  // -------------------------------------------------------------------
  // master: ARVALID nisko w resecie, trzymany do ARREADY, adres stabilny
  when(reset)(assume(!ar.valid))
  when(stepValid && past(ar.valid && !ar.ready)) {
    assume(ar.valid)
    assume(stable(ar.payload))
  }
  // slave: RVALID nisko w resecie, trzymany do RREADY, dane i RRESP
  // stabilne (częsty błąd: dane "płyną", bo rejestr źródłowy się zmienia)
  when(reset)(assert(!r.valid))
  when(stepValid && past(r.valid && !r.ready)) {
    assert(r.valid)
    assert(stable(r.payload))
  }

  // -------------------------------------------------------------------
  // KROK R2: przyczynowość - R tylko w odpowiedzi na przyjęty AR
  // -------------------------------------------------------------------
  val arPending = Reg(UInt(log2Up(maxOutstanding + 2) bits)) init(0)
  arPending := arPending + U(ar.fire) - U(r.fire)

  when(active) {
    // arPending to stan sprzed tego cyklu, więc RVALID w tym samym
    // cyklu co handshake AR (zabronione przez spec) też zostanie złapany
    when(r.valid)(assert(arPending =/= 0))
    assert(arPending <= maxOutstanding)
  }

  // -------------------------------------------------------------------
  // KROK R3: cover
  // -------------------------------------------------------------------
  val rCount = Reg(UInt(3 bits)) init(0)
  when(r.fire && rCount =/= 7)(rCount := rCount + 1)

  cover(r.fire)                        // jakikolwiek odczyt się kończy
  cover(rCount === 2)                  // dwa odczyty po kolei
  cover(r.valid && !r.ready)           // backpressure na R
  cover(ar.fire && axi.aw.fire)        // odczyt i zapis w tym samym cyklu
  cover(r.valid && axi.b.valid)        // obie odpowiedzi czekają naraz

  // -------------------------------------------------------------------
  // KROK R4: ograniczona latencja odpowiedzi R
  // -------------------------------------------------------------------
  val waiting = arPending =/= 0 && !r.valid
  val waitCnt = Reg(UInt(log2Up(maxLatency + 1) bits)) init(0)
  when(waiting)(waitCnt := waitCnt + 1) otherwise (waitCnt := 0)
  when(active)(assert(waitCnt < maxLatency))
}

// =====================================================================
// KROK D: poprawność danych - odczyt zwraca ostatnio zapisaną wartość.
//
// Trik z anyconst: solver wybiera JEDEN dowolny adres fAddr. Checker
// trzyma tylko kopię (shadow) rejestru pod tym adresem. Skoro dowód
// przechodzi dla dowolnego fAddr, to przechodzi dla każdego adresu.
//
// sameReg mówi, czy dwa adresy trafiają w ten sam rejestr (dekodowanie
// slave'a, np. aliasy). Wersja dla maxOutstanding = 1.
// =====================================================================
case class AxiLite4DataChecker(axi: AxiLite4,
                               wr: AxiLite4WriteChecker,
                               sameReg: (UInt, UInt) => Bool,
                               resetValue: UInt => Bits) extends Area {
  import axi.{aw, w, b, ar, r}
  val dw   = axi.config.dataWidth
  val OKAY = B"00"

  val fAddr = UInt(axi.config.addressWidth bits)
  anyconst(fAddr)

  // wartość rejestru pod fAddr po resecie (zależy od fAddr, więc nie jako init)
  val rstValue = resetValue(fAddr)

  // --- strona zapisu: zapamiętaj trwający zapis, zatwierdź go na B ---
  val shadow = Reg(Bits(dw bits))
  when(wr.reset)(shadow := rstValue)
  val wrHit  = Reg(Bool()) init(False)
  val wrData = Reg(Bits(dw bits)) init(0)
  val wrStrb = Reg(Bits(dw / 8 bits)) init(0)
  when(aw.fire)(wrHit := sameReg(aw.payload.addr, fAddr))
  when(w.fire) {
    wrData := w.payload.data
    wrStrb := w.payload.strb
  }

  // shadow po nałożeniu trwającego zapisu z uwzględnieniem WSTRB
  val merged = Bits(dw bits)
  for (i <- 0 until dw / 8) {
    merged(i * 8, 8 bits) := wrStrb(i) ? wrData(i * 8, 8 bits) | shadow(i * 8, 8 bits)
  }
  // zapis jest "widoczny" najpóźniej po odpowiedzi B z OKAY
  when(b.fire && wrHit && b.payload.resp === OKAY)(shadow := merged)

  // --- strona odczytu ---
  // AXI nie porządkuje odczytów względem zapisów, więc sprawdzamy tylko
  // odczyty, w trakcie których żaden zapis nie był w toku (zachowawczo).
  val writeBusy = wr.awPending =/= 0 || wr.wPending =/= 0 || aw.fire || w.fire

  val rdCheck  = RegInit(False)
  val rdExpect = Reg(Bits(dw bits)) init(0)
  when(r.fire)(rdCheck := False)
  when(aw.fire || w.fire)(rdCheck := False)
  when(ar.fire) { // ostatnie przypisanie wygrywa, więc to ma priorytet
    rdCheck  := sameReg(ar.payload.addr, fAddr) && !writeBusy
    rdExpect := shadow
  }

  when(wr.active && r.valid && rdCheck && r.payload.resp === OKAY) {
    assert(r.payload.data === rdExpect)
  }

  cover(r.fire && rdCheck)                                // sprawdzenie w ogóle zachodzi
  cover(r.fire && rdCheck && r.payload.data =/= rstValue) // zapis, potem odczyt tej wartości
}

object AxiLiteSlaveFormalRun extends App {
  val versions = AxiLiteSlaveVersions(AxiLiteCfg(regCount = 4))
  val name = args.headOption.getOrElse("ref")
  FormalConfig
    .withSyncResetDefault // faxil_slave zakłada reset synchroniczny
    .withBMC(20)          // szukaj błędu do 20 taktów od resetu
    .withProve(10)        // BMC + indukcja: dowód dla dowolnie długiego przebiegu
    .withCover(20)        // pokaż, że stany z cover() w faxil_slave są osiągalne
    .doVerify(new AxiLiteSlaveFormal_faxil(versions.get(name)))
}

object AxiLiteSlaveFormalExRun extends App {
  val versions = AxiLiteSlaveVersions(AxiLiteCfg(regCount = 4))
  FormalConfig
    .withBMC(20)
    .withProve(20)
    .withCover(20)
    .doVerify(new Component {
      val dut_ = versions.get(args.headOption.getOrElse("ref"))
      val dut = FormalDut(dut_)
      val axi = dut.io.bus
      assumeInitial(ClockDomain.current.isResetActive)

      anyseq(axi.aw.valid); anyseq(axi.aw.payload)
      anyseq(axi.w.valid);  anyseq(axi.w.payload)
      anyseq(axi.b.ready)
      anyseq(axi.ar.valid); anyseq(axi.ar.payload)
      anyseq(axi.r.ready)

      val wr   = AxiLite4WriteChecker(axi, maxOutstanding = 1, maxLatency = 8)
      val rd   = AxiLite4ReadChecker(axi, maxOutstanding = 1, maxLatency = 8)
      val data = AxiLite4DataChecker(
        axi, wr,
        sameReg    = (a, b) => a(3 downto 2) === b(3 downto 2), // dekodowanie jak w DUT
        resetValue = a => Vec(dut_.fInitValues.map(v => B(v, axi.config.dataWidth bits)))(a(3 downto 2))
      )

      // ---------------------------------------------------------------
      // KROK 5: niezmienniki specyficzne dla TEGO DUT, potrzebne tylko
      // do k-indukcji (withProve). Wiążą stan checkerów ze stanem DUT.
      // pull() wyciąga sygnał wewnętrzny DUT do testbencha.
      //
      // Jak w AxiLiteSlaveFormal_faxil: dut ma typ AxiLiteSlave, więc
      // korzystamy tylko z hooków f* zdefiniowanych przez każdą implementację
      // (fAwrOutstanding, fWrOutstanding, fRdOutstanding, fRegs).
      // ---------------------------------------------------------------
      val fAwr  = dut.fAwrOutstanding.pull()
      val fWr   = dut.fWrOutstanding.pull()
      val fRd   = dut.fRdOutstanding.pull()
      val regs  = dut.fRegs.pull()
      val reg   = regs(data.fAddr(axi.config.addressWidth - 1 downto 2))

      when(wr.active) {
        // liczniki checkerów == "ile w toku" wyliczone ze stanu DUT
        assert(wr.awPending === fAwr.resized)
        assert(wr.wPending  === fWr.resized)
        assert(rd.arPending === fRd.resized)

        // dane: rejestr pod fAddr zgadza się z kopią w checkerze
        // warunek jak przy aktualizacji shadow w checkerze (B z OKAY)
        when(axi.b.valid && data.wrHit && axi.b.resp === data.OKAY) {
          assert(reg === data.merged)  // DUT już zapisał, checker czeka na B
        } otherwise {
          assert(reg === data.shadow)
        }
        // trwa sprawdzany odczyt: odpowiedź R w toku; żaden zapis go nie przeciął,
        // więc oczekiwana wartość wciąż równa się kopii. Dane tylko przy RVALID
        // (DUT może mieć dowolną latencję między AR a R).
        when(data.rdCheck) {
          assert(rd.arPending =/= 0)
          assert(wr.awPending === 0 && wr.wPending === 0)
          assert(data.rdExpect === data.shadow)
          when(axi.r.valid && axi.r.resp === data.OKAY)(assert(axi.r.data === data.rdExpect))
        }
      }
    })
}
