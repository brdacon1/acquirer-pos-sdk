package com.acquirer.pos.simulation

import com.acquirer.pos.mockdata.FakeData
import com.acquirer.pos.mockdata.SimulatedTerminal
import com.acquirer.pos.sdk.AcquirerPos
import com.acquirer.pos.sdk.EntryMode
import com.acquirer.terminal.contract.DeviceCapability
import com.acquirer.terminal.contract.DeviceInfo
import com.acquirer.terminal.contract.EntryMode as CoreEntryMode
import com.acquirer.terminal.simulator.ChipProfile
import com.acquirer.terminal.simulator.FakeDevice

/** Capacidades do terminal simulado. Os nomes são os de `DeviceCapability`, traduzidos internamente. */
public enum class SimulatedCapability { CONTACT, CONTACTLESS, MAGSTRIPE, PIN_PAD, PRINTER }

/**
 * Perfil do terminal simulado, só com tipos públicos. [cardPin] é a senha do cartão simulado (chip);
 * null quer dizer que o cartão não pede senha.
 */
public data class SimulationProfile(
    val model: String,
    val serial: String,
    val capabilities: Set<SimulatedCapability>,
    val contactlessMaxAmountCents: Long?,
    val cardPin: String? = null,
    val cardPinAttempts: Int = 3,
)

/**
 * Terminal simulado pronto para uso: o SDK público e as ações do cliente (aproximar ou inserir o cartão,
 * digitar a senha). Nada aqui expõe o núcleo: [sdk] é o contrato, e as ações recebem tipos públicos.
 */
public class SimulatedPos private constructor(
    public val sdk: AcquirerPos,
    private val device: FakeDevice,
) {
    /** O cliente aproxima (CONTACTLESS) ou insere (CHIP) o cartão no leitor simulado. */
    public fun presentCard(mode: EntryMode) {
        device.insertCard(mode.toCore())
    }

    /** Dígitos digitados no PIN pad simulado. */
    public fun enterPin(digits: String) {
        device.submitPin(digits)
    }

    public companion object {
        /** Monta o SDK real sobre os fakes, publica a configuração e deixa o leitor esperando o cliente. */
        public fun create(profile: SimulationProfile): SimulatedPos {
            val device = FakeDevice(
                deviceInfo = DeviceInfo(
                    serial = profile.serial,
                    model = profile.model,
                    firmware = "sim-1.0.0",
                    kernelVersion = "simulated-kernel",
                    tamperFree = true,
                    capabilities = profile.capabilities.mapTo(mutableSetOf()) { DeviceCapability.valueOf(it.name) },
                ),
            )
            // O cartão só entra quando o cliente escolhe aproximar ou inserir (o SDK espera).
            device.holdNextCards(true)
            val terminal = SimulatedTerminal(
                chip = ChipProfile(pin = profile.cardPin, pinAttempts = profile.cardPinAttempts),
                device = device,
                config = FakeData.terminalConfig(contactlessMaxAmount = profile.contactlessMaxAmountCents),
            )
            terminal.publish()
            return SimulatedPos(terminal.sdk, device)
        }
    }
}

private fun EntryMode.toCore(): CoreEntryMode = when (this) {
    EntryMode.CHIP -> CoreEntryMode.CHIP
    EntryMode.CONTACTLESS -> CoreEntryMode.CONTACTLESS
    EntryMode.MAGSTRIPE, EntryMode.MANUAL -> error("o simulador só apresenta chip ou aproximação")
}
