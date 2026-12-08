package newhope.sandbox

import spinal.core._
import spinal.lib.{math => _, _}   // wszystko z spinal.lib poza math
import spinal.lib.fsm._
import newhope.vertebra.sim.{SimEnv,SimBackend}
import scala.reflect.{ClassTag, classTag}
import spinal.lib.bus.amba4.axilite._
import spinal.core.sim._
import spinal.lib.bus.amba4.axilite.sim.AxiLite4Driver
import spinal.core.formal._

case class AxiLiteCfg(regCount : Int = 4, dataWidth : Int = 32) {
    val validAddrBits = log2Up(regCount)
    val cfg = AxiLite4Config(addressWidth = validAddrBits + 2, dataWidth = dataWidth)
}

abstract class AxiLiteSlave(c : AxiLiteCfg) extends Component {
    // Dolne 2 bity adresu mówią, który bajt w słowie, 
    // a pozostałe bity mówią, które słowo, czyli który rejestr.
    val io = new Bundle {
        val bus = slave(AxiLite4(c.cfg))
    }

   // --- tylko dla weryfikacji formalnej (prove) ---
   // Ile transakcji jest w toku, wyliczone ze stanu TEJ implementacji.
   // Muszą powiązać rejestry tego slave'a z licznikami faxil_slave.
   def fAwrOutstanding: UInt
   def fWrOutstanding:  UInt
   def fRdOutstanding:  UInt
   // Aktualna zawartość rejestrów (dla niezmienników danych w AxiLiteSlaveFormalExRun)
   def fRegs: Vec[Bits]
   // Wartości rejestrów po resecie (zwykła Scala, nie sprzęt)
   def fInitValues: Seq[BigInt]
}

case class RefAxiLiteSlave(c : AxiLiteCfg) extends AxiLiteSlave(c) {
    import c._
    val regs = Vec.fill(regCount)(Reg(Bits(dataWidth bits)) init(0))
    // AxiLite4SlaveFactory wystawia RDATA kombinacyjnie z rejestru (za halfPipe
    // jest tylko adres AR), więc zapis w trakcie czekającej odpowiedzi R zmienia
    // RDATA - naruszenie AXI (wykryte formalnie, faxil_slave.v:334).
    // Poprawka: payload R przez rejestr (m2sPipe), jak halfPipe w AxiLiteSlave_hp.
    val bus = cloneOf(io.bus)                      // szyna widziana przez fabrykę
    bus.aw   << io.bus.aw
    bus.w    << io.bus.w
    io.bus.b << bus.b
    bus.ar   << io.bus.ar.haltWhen(io.bus.r.valid) // najwyżej 1 odczyt w toku
    io.bus.r << bus.r.m2sPipe()                    // RDATA stabilne do RREADY

    val ctrl = new AxiLite4SlaveFactory(bus, useWriteStrobes = true) // domyślnie WSTRB jest ignorowany
    for (i <- 0 until regCount) ctrl.readAndWrite(regs(i), address = i*cfg.bytePerWord)

    val fAwrOutstanding = io.bus.b.valid.asUInt
    val fWrOutstanding  = io.bus.b.valid.asUInt
    val fRdOutstanding  = ctrl.readDataStage.valid.asUInt +^ io.bus.r.valid.asUInt
    val fRegs           = regs
    val fInitValues     = Seq.fill(regCount)(BigInt(0))
}

case class AxiLiteSlave_mem(c : AxiLiteCfg) extends AxiLiteSlave(c) {
import c._
   val regs = Mem(Bits(dataWidth bits), (1 to regCount).map(B(_, dataWidth bits)))   

   // READ
   val rValid  = Reg(Bool()) init(False)

   when(io.bus.ar.valid && !rValid) {
      rValid  := True
   }

   when(io.bus.r.fire) {
      rValid := False
   }
   
   // readSync dodaje rejestr
   io.bus.r.payload.data := regs.readSync(
      address = io.bus.ar.addr(validAddrBits + 1 downto 2),
      enable  = io.bus.ar.fire
   )

   io.bus.r.payload.resp := AxiLite4.resp.OKAY
   io.bus.ar.ready := !rValid
   io.bus.r.valid  := rValid

   // WRITE
   io.bus.aw.ready := False
   io.bus.w.ready := False
   io.bus.b.valid  := False
   io.bus.b.payload.assignDontCare()

    val fAwrOutstanding = io.bus.b.valid.asUInt
    val fWrOutstanding  = io.bus.b.valid.asUInt
    val fRdOutstanding  = io.bus.r.valid.asUInt
    val fRegs           = Vec((0 until regCount).map(i => regs.readAsync(U(i, validAddrBits bits), readUnderWrite = writeFirst)))
    val fInitValues     = (1 to regCount).map(BigInt(_))
}

// AW i W muszą być jednocześnie wystawione (i.e. valid)
case class AxiLiteSlaveWrite01(bus : AxiLite4, addrBits: Int)(write: (UInt,Bits,Bits) => Unit) extends Area {
   val bValid  = Reg(Bool()) init(False)
   val doWrite = bus.aw.valid && bus.w.valid && !bValid
   val addr  = bus.aw.addr(addrBits + 1 downto 2)
   
   when(doWrite) {
      write(addr, bus.w.data, bus.w.strb)
      bValid := True
   }
   when(bus.b.fire) { bValid := False }
   bus.aw.ready := doWrite
   bus.w.ready  := doWrite
   bus.b.valid  := bValid
   bus.b.resp   := AxiLite4.resp.OKAY

  val fAwrOutstanding = bValid.asUInt
  val fWrOutstanding  = bValid.asUInt
}

// wersja halfPipe
case class AxiLiteSlave_hp(c : AxiLiteCfg) extends AxiLiteSlave(c) {
import c._
   val regs = Vec((1 to regCount).map(i => Reg(Bits(dataWidth bits)) init(i)))

   // READ
   io.bus.r << io.bus.ar.translateWith {
      val rsp = AxiLite4R(cfg)
      val rdAddr = io.bus.ar.addr(validAddrBits + 1 downto 2)
      rsp.data := regs(rdAddr)
      rsp.resp := AxiLite4.resp.OKAY
      rsp
   }.halfPipe()

   // WRITE
   // 1. Bufory na wejściach: każdy kanał przyjmowany niezależnie, ready z rejestru
   val aw = io.bus.aw.halfPipe()
   val w  = io.bus.w.halfPipe()
   // 2. Połączenie: cmd jest ważny, gdy mamy i adres, i dane
   val cmd = StreamJoin(aw, w)     // Stream[TupleBundle2[AxiLite4Ax, AxiLite4W]]
   // 3. Efekt uboczny: zapis w chwili konsumpcji cmd
   when(cmd.fire) {
      val addr = cmd.payload._1.addr(validAddrBits + 1 downto 2)
      for (b <- 0 until dataWidth / 8) {
         when(cmd.payload._2.strb(b)) {
            regs(addr)(b*8, 8 bits) := cmd.payload._2.data(b * 8, 8 bits)
         }
      }
   }
   // 4. Odpowiedź: strumień komend zamieniony na strumień odpowiedzi B
   io.bus.b << cmd.translateWith {
      val rsp = AxiLite4B(c.cfg)
      rsp.resp := AxiLite4.resp.OKAY
      rsp
   }.halfPipe()

   val fAwrOutstanding = aw.valid.asUInt +^ io.bus.b.valid.asUInt
   val fWrOutstanding  = w.valid.asUInt  +^ io.bus.b.valid.asUInt
   val fRdOutstanding  = io.bus.r.valid.asUInt
   val fRegs           = regs
   val fInitValues     = (1 to regCount).map(BigInt(_))
}

case class AxiLiteSlaveRead(bus : AxiLite4, addrBits: Int)(read: UInt => Bits) extends Area {
   val rValid = RegInit(False)
   val rData  = Reg(Bits(bus.config.dataWidth bits))
   
   when(bus.ar.fire) {
      rData  := read(bus.ar.addr(addrBits + 1 downto 2))
      rValid := True
   }
   when(bus.r.fire) {
      rValid := False
   }
   bus.ar.ready := !rValid
   bus.r.valid  := rValid
   bus.r.data   := rData
   bus.r.resp   := AxiLite4.resp.OKAY

   /*
   Dwie rzeczy są tu ważne:
   - val, nie def. Logika powstaje wtedy w momencie konstrukcji, czyli w kontekście DUT. def wywołany 
     z wrappera stworzyłby operatory +^ w kontekście wrappera, czytające wewnętrzne rejestry dziecka, 
     i Spinal zgłosiłby hierarchy violation.
   - Kolejność. W Scali val inicjalizują się po kolei. Gdyby fAwrOutstanding stało przed val bValid, 
     dostałbyś NullPointerException przy elaboracji.
   */
   val fRdOutstanding = rValid.asUInt
}

case class AxiLiteSlaveWrite(bus : AxiLite4, addrBits: Int)(write: (UInt,Bits,Bits) => Unit) extends Area {
   val hasAddr = RegInit(False)
   val addr    = Reg(UInt(addrBits bits))
   bus.aw.ready := !hasAddr
   when(bus.aw.fire) {
      hasAddr := True
      addr  := bus.aw.addr(addrBits+1 downto 2)
   }

   val hasPayload = RegInit(False)
   val wPayload   = Reg(AxiLite4W(bus.config))
   bus.w.ready  := !hasPayload
   when(bus.w.fire) {
      hasPayload   := True
      wPayload := bus.w.payload
   }

   val bValid  = RegInit(False)
   bus.b.valid := bValid
   bus.b.resp  := AxiLite4.resp.OKAY
   when(hasAddr && hasPayload && !bValid) {
      write(addr, wPayload.data, wPayload.strb)
      bValid  := True
      hasAddr := False
      hasPayload := False
   }
   when(bus.b.fire) { bValid := False }

   // NA KOŃCU Area: odwołuje się do bValid, który musi już istnieć
  val fAwrOutstanding = hasAddr.asUInt    +^ bValid.asUInt
  val fWrOutstanding  = hasPayload.asUInt +^ bValid.asUInt
}

case class AxiLiteSlave_last(c : AxiLiteCfg) extends AxiLiteSlave(c) {
import c._
   val regs = Vec((1 to regCount).map(i => Reg(Bits(dataWidth bits)) init(i)))

   val reader = AxiLiteSlaveRead(io.bus, validAddrBits)(addr => regs(addr))
   val writer = AxiLiteSlaveWrite(io.bus, validAddrBits) { (addr,value,strb) =>
      for (b <- 0 until dataWidth / 8) {
         when(strb(b)) {
            regs(addr)(b*8, 8 bits) := value(b * 8, 8 bits)
         }
      }
   }
   val fAwrOutstanding = writer.fAwrOutstanding
   val fWrOutstanding  = writer.fWrOutstanding
   val fRdOutstanding  = reader.fRdOutstanding
   val fRegs           = regs
   val fInitValues     = (1 to regCount).map(BigInt(_))
}

case class AxiLiteSlaveVersions(c: AxiLiteCfg) {

  private case class Variant(className: String, factory: () => AxiLiteSlave)

  private def variant[T <: AxiLiteSlave : ClassTag](f: => T): Variant =
    Variant(classTag[T].runtimeClass.getSimpleName, () => f)

  private val variants: Map[String, Variant] = Map(
    "ref" -> variant(RefAxiLiteSlave(c)),
    "mem"  -> variant(AxiLiteSlave_mem(c)),
    "hp"  -> variant(AxiLiteSlave_hp(c)),
    "last"  -> variant(AxiLiteSlave_last(c)),
  )

  val names: Seq[String] = variants.keys.toSeq.sorted

  private def resolve(name: String): Variant =
    variants.getOrElse(name, throw new IllegalArgumentException(
      s"Nieznany komponent: '$name'. Dostępne: ${names.mkString(", ")}"))

  def compile(name: String): SimCompiled[AxiLiteSlave] = {
    val v = resolve(name)
    Config.sim
      .workspaceName(s"${v.className}_${SimBackend.default.label}")
      .withFstWave
      .compile(v.factory())
  }

  def gen(name: String): Unit = {
    val v = resolve(name)
    Config.spinal.generateVerilog(v.factory())
  }

  def get(name: String) = resolve(name).factory()
}

object AxiLiteSlaveVerilog extends App {
   val versions = AxiLiteSlaveVersions(AxiLiteCfg(regCount = 4))
    
    args.toList match {
        case Nil   => versions.names.foreach(versions.gen)
        case names => names.foreach(versions.gen)
    }
}

object AxiLiteSlaveSim extends App {
    val versions = AxiLiteSlaveVersions(AxiLiteCfg(regCount = 4))
    val name = args.headOption.getOrElse("ref")
    lazy val compiled = versions.compile(name)

    compiled.doSim("read-only") { dut =>
        dut.clockDomain.forkStimulus(period = 10)
        val master = AxiLite4Driver(dut.io.bus, dut.clockDomain) 
        dut.clockDomain.waitSampling(5)
        for (addr <- 0 until 4) {
            val r0 = master.read(addr * 4)
            println(f"reg$addr = 0x$r0%08x")
        }

        dut.clockDomain.waitSampling(10)
    }

    compiled.doSim("write-read") { dut =>
        dut.clockDomain.forkStimulus(period = 10)
        val master = AxiLite4Driver(dut.io.bus, dut.clockDomain) 
        dut.clockDomain.waitSampling(5)
        master.write(0x0, 0xCAFEBABEL)
        master.write(0x4, 0x12345678)
        val r0 = master.read(0x0)
        println(f"reg0 = 0x$r0%08x")
        assert(r0 == 0xCAFEBABEL)

        dut.clockDomain.waitSampling(10)
    }

}

