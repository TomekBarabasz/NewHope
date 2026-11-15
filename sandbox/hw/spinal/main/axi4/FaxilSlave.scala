package newhope.sandbox

import spinal.core._

/** Plik właściwości AXI4-Lite od ZipCPU (wb2axip, Apache 2.0) jako BlackBox.
  *
  * Wszystkie porty AXI są wejściami: moduł tylko podgląda szynę.
  * Wewnątrz ma `assume` dla sygnałów mastera i `assert` dla sygnałów slave'a.
  * Na wyjściu wystawia liczniki transakcji w toku, potrzebne do indukcji.
  */
class FaxilSlave(addrWidth: Int, dataWidth: Int = 32, lgDepth: Int = 4) extends BlackBox {
  setDefinitionName("faxil_slave")

  addGenerics(
    "C_AXI_DATA_WIDTH" -> dataWidth,
    "C_AXI_ADDR_WIDTH" -> addrWidth,
    "F_LGDEPTH"        -> lgDepth,
    // Musi być 0: rejestry wygenerowane przez Spinal nie mają wartości
    // początkowych (initial), tylko reset. Z 1 faxil sprawdza bvalid/rvalid
    // w kroku 0, zanim reset zadziała, i od razu zgłasza błąd.
    "F_OPT_INITIAL"    -> 0
  )

  val io = new Bundle {
    val i_clk         = in Bool()
    val i_axi_reset_n = in Bool()

    val i_axi_awvalid = in Bool()
    val i_axi_awready = in Bool()
    val i_axi_awaddr  = in Bits(addrWidth bits)
    val i_axi_awprot  = in Bits(3 bits)

    val i_axi_wvalid  = in Bool()
    val i_axi_wready  = in Bool()
    val i_axi_wdata   = in Bits(dataWidth bits)
    val i_axi_wstrb   = in Bits(dataWidth / 8 bits)

    val i_axi_bvalid  = in Bool()
    val i_axi_bready  = in Bool()
    val i_axi_bresp   = in Bits(2 bits)

    val i_axi_arvalid = in Bool()
    val i_axi_arready = in Bool()
    val i_axi_araddr  = in Bits(addrWidth bits)
    val i_axi_arprot  = in Bits(3 bits)

    val i_axi_rvalid  = in Bool()
    val i_axi_rready  = in Bool()
    val i_axi_rdata   = in Bits(dataWidth bits)
    val i_axi_rresp   = in Bits(2 bits)

    val f_axi_rd_outstanding  = out UInt(lgDepth bits)
    val f_axi_wr_outstanding  = out UInt(lgDepth bits)
    val f_axi_awr_outstanding = out UInt(lgDepth bits)
  }
  noIoPrefix()

  // Spinal ma reset aktywny wysokim stanem, faxil oczekuje i_axi_reset_n.
  // resetActiveLevel = LOW sprawia, że Spinal sam go zaneguje.
  mapCurrentClockDomain(clock = io.i_clk, reset = io.i_axi_reset_n, resetActiveLevel = LOW)

  // Ścieżka względem katalogu projektu. Spinal skopiuje plik do workspace'u
  // i dopisze go do wygenerowanego pliku .sby.
  addRTLPath("formal/faxil_slave.v")
}
