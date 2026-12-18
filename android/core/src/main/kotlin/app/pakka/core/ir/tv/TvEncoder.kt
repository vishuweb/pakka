package app.pakka.core.ir.tv

import app.pakka.core.ir.IrPattern

enum class TvKey { VOL_UP, VOL_DOWN, MUTE, INPUT, DIGIT_0, DIGIT_1, DIGIT_2, DIGIT_3, DIGIT_4, DIGIT_5, DIGIT_6, DIGIT_7, DIGIT_8, DIGIT_9 }

interface TvEncoder {
    val id: String

    /** [on] = true or false sends a discrete code; null sends the power toggle. */
    fun power(on: Boolean?): IrPattern

    /** True when [power] has real on and off codes; otherwise only the toggle exists and FR-TV-2 applies. */
    val discretePower: Boolean

    fun key(k: TvKey): IrPattern
}

/**
 * A TV whose remote sends one address and an 8-bit command per key. The command numbers are
 * the commonly published ones; each still has to be confirmed on a real TV (plan 1 C3 Step 6).
 */
internal class CommandTable(
    override val id: String,
    private val address: Int,
    private val on: Int,
    private val off: Int,
    private val toggle: Int,
    private val keys: Map<TvKey, Int>,
    private val encode: (address: Int, command: Int) -> Long,
    private val frame: (Long) -> IrPattern,
) : TvEncoder {
    init {
        require(keys.keys == TvKey.entries.toSet()) { "$id: every key needs a command" }
    }

    override val discretePower: Boolean get() = true

    override fun power(on: Boolean?): IrPattern = send(
        when (on) {
            true -> this.on
            false -> off
            null -> toggle
        },
    )

    override fun key(k: TvKey): IrPattern = send(keys.getValue(k))

    private fun send(command: Int) = frame(encode(address, command))
}

private fun digits(vararg commands: Int): Map<TvKey, Int> =
    commands.withIndex().associate { (i, c) -> TvKey.valueOf("DIGIT_$i") to c }

/** LG TVs: NEC, address 0x04 (research 02 §2.5: discrete power 0x20DF23DC / 0x20DFA35C). */
val LgTv: TvEncoder = CommandTable(
    id = "LG_TV",
    address = 0x04,
    on = 0xC4,
    off = 0xC5,
    toggle = 0x08,
    keys = mapOf(TvKey.VOL_UP to 0x02, TvKey.VOL_DOWN to 0x03, TvKey.MUTE to 0x09, TvKey.INPUT to 0x0B) +
        digits(0x10, 0x11, 0x12, 0x13, 0x14, 0x15, 0x16, 0x17, 0x18, 0x19),
    encode = Nec::encode,
    frame = { Nec.frame(it) },
)

/** Samsung TVs: Samsung32, customer 0x07 (research 02 §2.5: discrete power 0xE0E09966 / 0xE0E019E6). */
val SamsungTv: TvEncoder = CommandTable(
    id = "SAMSUNG_TV",
    address = 0x07,
    on = 0x99,
    off = 0x98,
    toggle = 0x02,
    keys = mapOf(TvKey.VOL_UP to 0x07, TvKey.VOL_DOWN to 0x0B, TvKey.MUTE to 0x0F, TvKey.INPUT to 0x01) +
        digits(0x11, 0x04, 0x05, 0x06, 0x08, 0x09, 0x0A, 0x0C, 0x0D, 0x0E),
    encode = Samsung32::encode,
    frame = Samsung32::frame,
)

/** Sony TVs: SIRC-12, address 1, three copies (research 02 §2.5: discrete power 0x750 / 0xF50). */
val SonyTv: TvEncoder = CommandTable(
    id = "SONY_TV",
    address = 0x01,
    on = 0x2E,
    off = 0x2F,
    toggle = 0x15,
    keys = mapOf(TvKey.VOL_UP to 0x12, TvKey.VOL_DOWN to 0x13, TvKey.MUTE to 0x14, TvKey.INPUT to 0x25) +
        digits(0x09, 0x00, 0x01, 0x02, 0x03, 0x04, 0x05, 0x06, 0x07, 0x08),
    encode = Sirc::encode,
    frame = { Sirc.frame(it) },
)

/**
 * A set-top box on RC6-6-20 ([Rc6.mode6x20]). Its power is a toggle, so FR-TV-2 applies. The trailer bit flips on
 * every press and is kept per box, so two presses of one key are never taken as one held key (research 02 §2.5).
 * A key with no known code is refused rather than guessed.
 */
internal class Rc6Box(
    override val id: String,
    private val device: Int,
    private val sub: Int,
    private val powerCommand: Int,
    private val keys: Map<TvKey, Int>,
) : TvEncoder {
    private var toggle = false

    override val discretePower: Boolean get() = false

    override fun power(on: Boolean?): IrPattern = press(powerCommand)

    override fun key(k: TvKey): IrPattern = press(requireNotNull(keys[k]) { "$id: no code for $k" })

    @Synchronized
    private fun press(command: Int): IrPattern {
        toggle = !toggle
        return Rc6.frame(Rc6.mode6x20(device, sub, command, toggle), 24)
    }
}

/**
 * Tata Play: RC6-6-20, device 0 (research 02 §2.5, from a 2017 LIRC config; the numbers are RC6's standard ones:
 * 0x0C standby, 0x10 and 0x11 volume, 0x0D mute, 0x00–0x09 digits). Still to be confirmed on a real box.
 */
val TataPlayBox: TvEncoder = Rc6Box(
    id = "TATA_PLAY",
    device = 0x00,
    sub = 0x0,
    powerCommand = 0x0C,
    keys = mapOf(TvKey.VOL_UP to 0x10, TvKey.VOL_DOWN to 0x11, TvKey.MUTE to 0x0D) +
        (0..9).associate { TvKey.valueOf("DIGIT_$it") to it },
)

/** Set-top boxes, for favourite channels (FR-TV-1). */
object StbEncoders {
    val all: List<TvEncoder> = listOf(TataPlayBox)

    fun byId(id: String): TvEncoder = requireNotNull(all.firstOrNull { it.id == id }) { "unknown set-top box $id" }
}

object TvEncoders {
    val all: List<TvEncoder> = listOf(LgTv, SamsungTv, SonyTv)

    fun byId(id: String): TvEncoder = requireNotNull(all.firstOrNull { it.id == id }) { "unknown TV encoder $id" }
}
