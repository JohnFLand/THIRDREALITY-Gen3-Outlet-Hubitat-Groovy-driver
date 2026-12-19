/**
 * Third Reality Gen3 Plug w/Power Meter Support (Custom)
 * Device Driver for Hubitat Elevation
 *
 * Purpose:
 * Dedicated driver for Third Reality Gen 3 Zigbee outlet devices:
 * - Gen 3 Single Plug: 3RSP02064Z
 * - Gen 3 Dual Plug:   3RDP01072Z
 *
 * Implements the established outlet control, configuration, health-check,
 * and electrical/metering functionality from the Gen 2 reference driver.
 * This driver does NOT support Gen 2 models. Gen 3-specific proprietary
 * features are decoded where the Gen 3 protocol and physical-device reports
 * establish their attribute meanings. Supported configuration writes are
 * manufacturer-specific and are verified by read-back where available.
 *
 * Dual Plug note:
 * The current implementation retains the reference driver's single logical
 * outlet model. Independent outlet endpoint mapping and per-outlet metering
 * have not yet been verified and must not be inferred from the model name or
 * the endpoint-01 fingerprint alone.
 *
 * Notes:
 * Custom Health Check Implementation
 * - Intentionally NOT using Hubitat's native 'Health Check' capability.
 * - Hubitat's native capability exposes a redundant "Ping" UI control button
 *   and does not provide the phase-anchored scheduling, timeout guards, or trace
 *   logging behavior required by this driver architecture.
 **/
/**
 * Copyright 2026 James Shimota
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at:
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 **/
/**
 * Changelog:
 * v1.16    12/18/26    JohnLand    Conformed attribute naming to jshimota's Gen 3 Dual Plug driver: ledBrightness renamed to ledBrightnessPercentage (no unit suffix); powerText/energyText/amperageText/voltageText replaced by powerUnit/energyUnit/amperageUnit/voltageUnit/frequencyUnit ("<value> <unit>"); declared the frequency attribute. Obsolete current states are removed on the next preference save.
 * v1.15    12/18/26    JohnLand    Ported from jshimota's Dual Plug v1.5.3–v1.5.4: reporting configuration is sent only when a reporting threshold or device scale value changes (not on every preference save) and electrical + metering setup run as one batch; removed debug-only reporting-configuration reads from refresh(); decode the plug-reported Power Factor (0x0510, signed INT8 %) and prefer it over the calculated value; added Toggle power-restore option; quiet handling of optional Basic attribute 0x0010.
 * v1.14    12/18/26    JohnLand    Added setLedBrightness(level) command (0–100) for rule-driven LED changes; always writes, confirmed by readback, and keeps the LED preference in sync so a later preference save does not revert it.
 * v1.13    12/18/26    JohnLand    Added setCountdownOff(seconds) and setCountdownOn(seconds) commands for rule-driven countdowns. Commands always write (repeat calls restart the timer), are confirmed by readback, and do not alter preference change detection.
 * v1.12.2  12/18/26    JohnLand    Fixed Gen 3 preference writes never being sent (queueGen3PreferenceWrite reassigned its list parameter with += instead of mutating it), which broke LED brightness, countdown, threshold, and Metering Only Mode writes. Countdowns are now change-detected against the last applied value instead of the live device timer, readback tolerates a decrementing timer, and driver reset no longer re-arms countdowns.
 * v1.12.1  12/17/26    jshimota    Corrected escaped newline characters in Gen 3 preference readback handlers.
 * v1.11    12/17/26    jshimota    Added configurable Gen 3 power-rise and power-drop thresholds (1–3200 W) with change-detected manufacturer-specific writes and readback; clarified preference descriptions and default behavior.
 * v1.10    12/17/26    jshimota    Recognized FF03 manufacturer-specific Write Attributes acknowledgements separately; successful status 0x00 is debug-only, while failed writes remain warnings.
 * v1.09    12/17/26    jshimota    Added Metering Only Mode preference with manufacturer-specific write/read-back; mode forces relay ON to protect continuously powered loads.
 * v1.08    12/17/26    jshimota    Removed power-meter-capability qualifiers for Gen 3 models; added writable LED brightness and optional countdown OFF/ON preferences with change-detected manufacturer-specific writes and read-back.
 * v1.07    12/17/26    jshimota    Downgraded expected ZCL NOT_FOUND (0x8B) responses when querying unsupported/unconfigured reporting records to debug-level diagnostics; retained warnings for other reporting errors.
 * v1.06    12/17/26    jshimota    Corrected FF03 routing: identify the manufacturer cluster by cluster ID alone before generic response handling. Removed unreliable parsed-map command/cluster-specific guards.
 * v1.05    12/17/26    jshimota    Routed FF03 Read Attributes responses through the dedicated combined-record decoder before generic ZCL response handling. Preserved the device-specific first-record framing and subsequent status-byte framing; all proprietary features remain read-only.
 * v1.04    12/17/26    jshimota    Added decoding for Gen 3 FF03 combined responses, including countdown timers, power thresholds, and metering-only mode.
 * v1.03    12/17/26    jshimota    Added manufacturer-code-qualified read-only discovery and decoding for Gen 3 LED brightness, FF03 countdown, threshold, and metering-only attributes; added corresponding Hubitat attributes. No proprietary writes introduced.
 * v1.02    12/17/26    jshimota    Fixed cumulative energy reporting setup: added a 0.01 kWh default report threshold, retained configurable threshold support, increased energy precision to 0.001 kWh, and corrected reporting-configuration failure diagnostics.
 * v1.01    12/15/26    jshimota    Initial Gen 3 release: added 3RSP02064Z and 3RDP01072Z fingerprints; enabled established electrical/metering support for both models; removed Gen 2 fingerprints and model support.
 **/

static String version() { return '1.16' }
def timeStamp() { return "2026/12/18 5:24 PM" }

import groovy.transform.Field
import hubitat.zigbee.zcl.DataType
import java.math.RoundingMode

metadata {
    definition(
        name: "Third Reality Gen3 Plug w/Power Meter Support (Custom)",
        namespace: "jshimota", 
        author: "James Shimota"
    ) {
        capability "Actuator"
        capability "Configuration"
        capability "Current Meter"
        capability "Energy Meter"
        capability "Outlet"
        capability "Power Meter"
        capability "Refresh"
        capability "Sensor"
        capability "Switch"
        capability "Voltage Measurement"

        command "Health Check"
        command "toggle"
        command "updateFirmware"
        command "resetDriver"
        command "setLedBrightness", [[name: "level*", type: "NUMBER", description: "Indicator LED brightness, 0–100 (0 = off)."]]
        command "setCountdownOff", [[name: "seconds*", type: "NUMBER", description: "Turn OFF after this many seconds (0–65535). Only runs while the plug is ON. 0 cancels."]]
        command "setCountdownOn", [[name: "seconds*", type: "NUMBER", description: "Turn ON after this many seconds (0–65535). Only runs while the plug is OFF. 0 cancels."]]

        attribute "healthStatus", "enum", ["unknown", "offline", "online"]
        attribute "powerFactor", "number"
        attribute "frequency", "number"
        attribute "powerUnit", "string"
        attribute "energyUnit", "string"
        attribute "amperageUnit", "string"
        attribute "voltageUnit", "string"
        attribute "frequencyUnit", "string"
        attribute "applicationVersion", "number"
        attribute "ledBrightnessPercentage", "number"
        attribute "countdownOff", "number"
        attribute "countdownOn", "number"
        attribute "powerRiseThreshold", "number"
        attribute "powerDropThreshold", "number"
        attribute "meteringOnlyMode", "enum", ["off", "on"]

        fingerprint profileId: "0104", endpointId: "01", inClusters: "0000,0003,0004,0005,0006,0702,0B04,FF03", outClusters: "0006,0019", model: "3RSP02064Z", manufacturer: "Third Reality, Inc", controllerType: "ZGB"
        fingerprint profileId: "0104", endpointId: "01", inClusters: "0000,0003,0004,0005,0006,0702,0B04,FF03", outClusters: "0019", model: "3RDP01072Z", manufacturer: "Third Reality, Inc", controllerType: "ZGB"
    }

    preferences {
        input name: "meteringInfoNote", type: "hidden", title: "<b>Power, Energy, Amperage & Voltage Metering Explanation</b>", description: "<i><b>Power (`power` in Watts):</b> Instantaneous real-time electrical draw currently consumed by the connected load.<br><b>Energy (`energy` in kWh):</b> Total cumulative electrical usage accrued by the plug over time.<br><b>Current (`amperage` in Amps):</b> Instantaneous electrical current drawn by the connected load.<br><b>Voltage (`voltage` in Volts):</b> Instantaneous line voltage supplied to the plug.<br><b>Formatted Attributes:</b> `powerUnit` (\"X W\"), `energyUnit` (\"X kWh\"), `amperageUnit` (\"X A\"), `voltageUnit` (\"X V\"), and `frequencyUnit` (\"X Hz\") are available for tile visualization.</i>"

        input name: "powerRestore", type: "enum", title: "<b>Power Restore Mode</b>", options: PowerRestoreOpts.options, defaultValue: PowerRestoreOpts.defaultValue, description: "<i>Changes what happens when power is restored to outlet.</i>"
        input name: "HealthCheckInterval", type: "enum", title: "<b>Health Check Interval</b>", options: HealthCheckIntervalOpts.options, defaultValue: HealthCheckIntervalOpts.defaultValue, description: "<i>Changes how often the driver sends a Health Check request to verify device online status.<br><b>Note:</b> This is a custom driver implementation and is NOT the native Hubitat Elevation platform Health Check service.</i>"
        input name: "powerDelta", type: "number", title: "<b>Power Minimum Change (Watts)</b>", description: "<i>Minimum change in measured power required before a new value is recorded.</i>", range: "0.1..1500"
        input name: "energyDelta", type: "number", title: "<b>Energy Minimum Change (kWh)</b>", description: "<i>Minimum cumulative energy change before a new value is recorded. Default: 0.01 kWh (10 Wh).</i>", range: "0.001..100", defaultValue: 0.01
        input name: "amperageDelta", type: "number", title: "<b>Amperage Minimum Change (Amps)</b>", description: "<i>Minimum change in measured current required before a new value is recorded.</i>", range: "0.1..15"
        input name: "voltageDelta", type: "number", title: "<b>Voltage Minimum Change (Volts)</b>", description: "<i>Minimum change in measured voltage required before a new value is recorded.</i>", range: "1..100"

        input name: "ledBrightnessSetting", type: "number", title: "<b>LED Indicator Brightness (%)</b>", description: "<i>Sets the plug's indicator LED brightness. 0 = off, 100 = full brightness. Values from 0 to 100. The device retains this setting after a power cycle. The setLedBrightness command also updates this value, so rule-driven changes are not undone by a later preference save.</i>", range: "0..100", defaultValue: 2
        input name: "countdownOffSetting", type: "number", title: "<b>Countdown to Turn OFF (Seconds)</b>", description: "<i>Optional: when the plug is ON, set a countdown after which it turns OFF. Range: 0 to 65,535 seconds. Set to 0 to clear/disable the countdown. Leave blank to make no change. For automations, use the setCountdownOff command instead.</i>", range: "0..65535"
        input name: "countdownOnSetting", type: "number", title: "<b>Countdown to Turn ON (Seconds)</b>", description: "<i>Optional: when the plug is OFF, set a countdown after which it turns ON. Range: 0 to 65,535 seconds. Set to 0 to clear/disable the countdown. Leave blank to make no change. For automations, use the setCountdownOn command instead.</i>", range: "0..65535"

        input name: "powerRiseThresholdSetting", type: "number", title: "<b>Power Rise Threshold (Watts)</b>", description: "<i>Sets how large an increase in power draw must be before the plug sends an immediate power-change report. Lower values detect smaller increases; higher values ignore smaller fluctuations. Useful for detecting when an appliance starts or increases its activity. Range: 1–3,200 W. Default: 3,200 W (effectively disables rise-triggered reports for typical household loads).</i>", range: "1..3200", defaultValue: 3200
        input name: "powerDropThresholdSetting", type: "number", title: "<b>Power Drop Threshold (Watts)</b>", description: "<i>Sets how large a decrease in power draw must be before the plug sends an immediate power-change report. Lower values detect smaller decreases; higher values ignore smaller fluctuations. Useful for detecting when an appliance finishes a cycle or enters standby. Range: 1–3,200 W. Default: 3,200 W (effectively disables drop-triggered reports for typical household loads).</i>", range: "1..3200", defaultValue: 3200

        input name: "meteringOnlyModeSetting", type: "bool", title: "<b>Metering Only Mode</b>", description: "<i>When enabled, the plug forces its relay ON and prevents the outlet from being switched OFF, while continuing to report power and energy usage. Use for appliances that must remain powered (for example, a refrigerator, server, or network equipment). Disable this mode to restore normal outlet ON/OFF control. Default: Off.</i>", defaultValue: false

        input name: "logInfoEnable", type: "bool", title: "Logging - Enable Info Logging", description: "Enable to output normal activity to log<br>Default: <b>On</b>", defaultValue: true, required: true
        input name: "logErrorEnable", type: "bool", title: "Logging - Enable Error Logging", description: "Enable to output error activity to log<br>Default: <b>On</b>", defaultValue: true, required: true
        input name: "logWarnEnable", type: "bool", title: "Logging - Enable Warning Logging", description: "Enable to output warning activity to log<br>Default: <b>On</b>", defaultValue: true, required: true
        input name: "logDebugEnable", type: "bool", title: "Logging - Enable Debug Logging", description: "Enable to output debugging activity to log<br>Default: <b>Off</b><br>(Is turned on for 30 minutes after Initialized or first installed)", defaultValue: false, required: true
        input name: "logTraceEnable", type: "bool", title: "Logging - Enable Trace Logging", description: "Enable to output tracing activity to log<br>Default: <b>Off</b>", defaultValue: false, required: true
    }
}

private boolean supportsPowerMeter() {
    // Both supported Gen 3 models in this dedicated driver include power metering.
    return true
}

private void checkAndLogVersionDemarcation() {
    String currentVer = version()
    if (state.driverVersion != currentVer) {
        logTrace "=================== DRIVER VERSION UPDATE: v${currentVer} (${timeStamp()}) ==================="
        state.driverVersion = currentVer
    }
}

private BigDecimal getSettingBigDecimal(String key) {
    Object val = settings[key]
    if (val == null) return null
    try {
        return new BigDecimal(val.toString())
    } catch (Exception e) {
        logWarn "Failed to parse numerical preference [${key}]: ${val}"
        return null
    }
}

private BigDecimal getEnergyDelta() {
    BigDecimal configured = getSettingBigDecimal("energyDelta")
    return (configured != null && configured > 0) ? configured : 0.01G
}

/* =========================================================================================
   HUBITAT LIFECYCLE ROUTINES
   ========================================================================================= */

void installed() {
    checkAndLogVersionDemarcation()
    logInfo "Installing driver v${version()} (${timeStamp()})..."
    
    initializeHealthCheckPhase()

    sendEvent(name: "healthStatus", value: "unknown")
    sendEvent(name: "switch", value: "off")

    if (supportsPowerMeter()) {
        logInfo "Device model [${device.getDataValue('model')}] detected: Gen 3 power metering capabilities enabled."
        sendEvent(name: "amperage", value: 0.0G, unit: "A")
        sendEvent(name: "energy", value: 0.0G, unit: "kWh")
        sendEvent(name: "frequency", value: 0, unit: "Hz")
        sendEvent(name: "power", value: 0.0G, unit: "W")
        sendEvent(name: "voltage", value: 0, unit: "V")
        sendEvent(name: "powerFactor", value: 0.0G)
        ["powerUnit": "0.0 W", "energyUnit": "0.000 kWh", "amperageUnit": "0.0 A", "voltageUnit": "0 V", "frequencyUnit": "0 Hz"].each { String attr, String val ->
            sendEvent(name: attr, value: val)
        }
    } else {
        logInfo "Device model [${device.getDataValue('model') ?: 'Standard'}] detected: Operating in standard plug mode (no power metering)."
    }

    initialize(true)
}

void updated() {
    // Remove current-state entries for attributes renamed/replaced in v1.16
    // so the device page does not keep showing stale values.
    ["ledBrightness", "powerText", "energyText", "amperageText", "voltageText"].each { String obsolete ->
        device.deleteCurrentState(obsolete)
    }
    checkAndLogVersionDemarcation()
    logDebug "Preferences updated"
    
    state.remove("energyInKwh")
    state.remove("lastPowerUpdate")
    state.remove("attributes")
    state.remove("scheduleSegment")
    state.remove("scheduleMinuteOffset")

    // Clean up lingering legacy debounce state keys from earlier versions
    state.keySet().removeAll { it.startsWith("last_") || it.startsWith("lastTime_") }

    Map reportingPreferences = getReportingPreferenceSnapshot()
    Map previousReportingPreferences = (state.reportingPreferenceSnapshot instanceof Map) ? new LinkedHashMap(state.reportingPreferenceSnapshot as Map) : null
    state.reportingPreferenceSnapshot = reportingPreferences

    initialize(false)
    applyGen3PreferenceSettings()
    // Re-read the device after the preference pass, then reconcile once the
    // current values have had time to populate. This also handles first install.
    runIn(5, "refreshScheduled")
    runIn(10, "reconcileGen3Preferences")

    // Saving unrelated preferences (LED, logging, etc.) must not resend Zigbee
    // reporting configuration and occupy the command queue. Configure on the
    // first save after an upgrade/reset (no snapshot yet) or when a reporting
    // threshold actually changed. Scale/divisor changes trigger it separately.
    if (previousReportingPreferences == null || previousReportingPreferences != reportingPreferences) {
        logDebug "Electrical/metering reporting preferences changed; scheduling reporting configuration."
        scheduleCoalescedReportingConfig()
    }
}

private Map getReportingPreferenceSnapshot() {
    Map snapshot = [:]
    ["powerDelta", "energyDelta", "amperageDelta", "voltageDelta"].each { String key ->
        // Empty string rather than null so the snapshot round-trips through state unchanged.
        snapshot[key] = settings[key]?.toString() ?: ""
    }
    return snapshot
}

/**
 * Apply only Gen 3 settings whose preference values have changed.
 * This prevents unrelated preference saves from restarting countdown timers.
 * A countdown value of zero explicitly clears the timer; blank means no write.
 */
private void applyGen3PreferenceSettings() {
    List<String> cmds = []
    Map pending = (state.gen3PreferencePending instanceof Map) ? new LinkedHashMap(state.gen3PreferencePending as Map) : [:]

    // If the current device value is not known yet, read it first. This is
    // especially important for Metering Only Mode: do not overwrite an
    // existing device setting merely because the preference has a default.
    Integer led = getPreferenceInteger("ledBrightnessSetting", 0, 100)
    if (led != null) {
        Object current = device.currentValue("ledBrightnessPercentage")
        if (current == null) {
            cmds += zigbee.readAttribute(zigbee.BASIC_CLUSTER, 0xFF01, [mfgCode: 0x1407], DELAY_MS)
        } else if (current.toString() != led.toString()) {
            queueGen3PreferenceWrite(cmds, pending, "led", zigbee.BASIC_CLUSTER, 0xFF01, DataType.UINT8, led, [mfgCode: 0x1407], DELAY_MS, "LED brightness")
        } else {
            pending.remove("led")
        }
    }

    // Countdowns are one-shot timers, not persistent settings: the device value
    // changes on its own (counts down / returns to 0 when the timer fires).
    // Comparing against the device value would re-arm the timer on every
    // preference save or reconcile pass, so compare against the last value
    // this driver successfully applied instead.
    Map lastApplied = (state.gen3LastApplied instanceof Map) ? (state.gen3LastApplied as Map) : [:]

    Integer countdownOff = getPreferenceInteger("countdownOffSetting", 0, 65535)
    if (countdownOff != null) {
        if (lastApplied["countdownOff"]?.toString() != countdownOff.toString()) {
            queueGen3PreferenceWrite(cmds, pending, "countdownOff", 0xFF03, 0x0001, DataType.UINT16, countdownOff, [mfgCode: 0x1407], DELAY_MS, "countdown OFF")
        } else {
            pending.remove("countdownOff")
        }
    }

    Integer countdownOn = getPreferenceInteger("countdownOnSetting", 0, 65535)
    if (countdownOn != null) {
        if (lastApplied["countdownOn"]?.toString() != countdownOn.toString()) {
            queueGen3PreferenceWrite(cmds, pending, "countdownOn", 0xFF03, 0x0002, DataType.UINT16, countdownOn, [mfgCode: 0x1407], DELAY_MS, "countdown ON")
        } else {
            pending.remove("countdownOn")
        }
    }

    Integer rise = getPreferenceInteger("powerRiseThresholdSetting", 1, 3200)
    if (rise != null) {
        Object current = device.currentValue("powerRiseThreshold")
        if (current == null) {
            cmds += zigbee.readAttribute(0xFF03, [0x0040], [mfgCode: 0x1407], DELAY_MS)
        } else if (current.toString() != rise.toString()) {
            queueGen3PreferenceWrite(cmds, pending, "powerRise", 0xFF03, 0x0040, DataType.UINT16, rise, [mfgCode: 0x1407], DELAY_MS, "power-rise threshold")
        } else {
            pending.remove("powerRise")
        }
    }

    Integer drop = getPreferenceInteger("powerDropThresholdSetting", 1, 3200)
    if (drop != null) {
        Object current = device.currentValue("powerDropThreshold")
        if (current == null) {
            cmds += zigbee.readAttribute(0xFF03, [0x0041], [mfgCode: 0x1407], DELAY_MS)
        } else if (current.toString() != drop.toString()) {
            queueGen3PreferenceWrite(cmds, pending, "powerDrop", 0xFF03, 0x0041, DataType.UINT16, drop, [mfgCode: 0x1407], DELAY_MS, "power-drop threshold")
        } else {
            pending.remove("powerDrop")
        }
    }

    // Do not force Metering Only Off on first install/update. Read the
    // existing device value first, then apply only if it differs.
    if (settings.meteringOnlyModeSetting != null) {
        String desiredMode = (settings.meteringOnlyModeSetting == true) ? "on" : "off"
        Object currentMode = device.currentValue("meteringOnlyMode")
        if (currentMode == null) {
            cmds += zigbee.readAttribute(0xFF03, [0x0050], [mfgCode: 0x1407], DELAY_MS)
        } else if (currentMode.toString() != desiredMode) {
            queueGen3PreferenceWrite(cmds, pending, "meteringOnly", 0xFF03, 0x0050, DataType.UINT8, desiredMode == "on" ? 1 : 0, [mfgCode: 0x1407], DELAY_MS, "Metering Only Mode")
        } else {
            pending.remove("meteringOnly")
        }
    }

    state.gen3PreferencePending = pending
    if (cmds) {
        logDebug "Sending ${cmds.size()} Gen 3 preference/read command(s)."
        sendHubCommand(new hubitat.device.HubMultiAction(cmds, hubitat.device.Protocol.ZIGBEE))
    }
    if (pending) runIn(30, "expireGen3PreferenceWrites", [overwrite: true])
}

private Integer getPreferenceInteger(String key, int min, int max) {
    if (settings[key] == null) return null
    try {
        Integer value = settings[key].toString().toBigDecimal().intValue()
        if (value < min || value > max) {
            logWarn "Gen 3 preference [${key}] value ${value} is outside ${min}..${max}; ignoring."
            return null
        }
        return value
    } catch (Exception e) {
        logWarn "Unable to parse Gen 3 preference [${key}]: ${settings[key]}"
        return null
    }
}

private void queueGen3PreferenceWrite(List<String> cmds, Map pending, String key, int cluster, int attr, Object dataType, int value, Map options, int delayMs, String label) {
    if (pending[key]?.toString() == value.toString()) return
    logInfo "Setting Gen 3 ${label} to ${value}..."
    if (key in ["countdownOff", "countdownOn"]) setGen3CountdownSource(key, "preference")
    // NOTE: must mutate the caller's list in place. `cmds += ...` on a method
    // parameter only rebinds the local variable to a new list, so the write
    // commands were silently discarded in v1.08–v1.12.1.
    cmds.addAll(zigbee.writeAttribute(cluster, attr, dataType, value, options, delayMs))
    if (cluster == zigbee.BASIC_CLUSTER) {
        cmds.addAll(zigbee.readAttribute(cluster, attr, options, delayMs))
    } else {
        cmds.addAll(zigbee.readAttribute(cluster, [attr], options, delayMs))
    }
    pending[key] = value
}

private void confirmGen3PreferenceValue(String key, Object actualValue, String label) {
    Map pending = (state.gen3PreferencePending instanceof Map) ? new LinkedHashMap(state.gen3PreferencePending as Map) : [:]
    if (pending.containsKey(key)) {
        Object requested = pending[key]
        pending.remove(key)
        state.gen3PreferencePending = pending
        if (key in ["countdownOff", "countdownOn"]) {
            confirmGen3CountdownValue(key, requested, actualValue, label)
            return
        }
        if (requested.toString() == actualValue.toString()) {
            logInfo "Gen 3 ${label} confirmed by device readback: ${actualValue}."
        } else {
            logWarn "Gen 3 ${label} readback mismatch: requested ${requested}, device reports ${actualValue}. It will be eligible for retry on the next preference update."
        }
    }
}

/**
 * Countdown readback is a live timer, so an exact match is not expected: the
 * value may already have decremented by the time the read is answered.
 * A non-zero value no larger than requested means the timer is armed.
 * Zero after a non-zero request means the device did not arm it (typically
 * because the plug was already in the target state), so it is not recorded
 * as applied and the next preference save will try again.
 */
private void confirmGen3CountdownValue(String key, Object requested, Object actualValue, String label) {
    final boolean fromCommand = (takeGen3CountdownSource(key) == "command")
    long req, act
    try {
        req = requested.toString().toLong()
        act = actualValue.toString().toLong()
    } catch (Exception e) {
        logWarn "Gen 3 ${label} readback could not be compared: requested ${requested}, device reports ${actualValue}."
        return
    }
    if ((req == 0 && act == 0) || (req > 0 && act > 0 && act <= req)) {
        if (!fromCommand) rememberGen3AppliedValue(key, req)
        logInfo "Gen 3 ${label} accepted by device: requested ${req} s, device reports ${act} s."
    } else if (req > 0 && act == 0) {
        String needs = (key == "countdownOff") ? "ON" : "OFF"
        String retry = fromCommand ? "send the command again" : "save preferences again"
        logWarn "Gen 3 ${label} of ${req} s was written but the device reports no active countdown. This countdown only runs while the plug is ${needs}; switch it ${needs} and ${retry}."
    } else {
        String retry = fromCommand ? "Send the command again to retry." : "It will be eligible for retry on the next preference update."
        logWarn "Gen 3 ${label} readback mismatch: requested ${req}, device reports ${act}. ${retry}"
    }
}

private void rememberGen3AppliedValue(String key, Object value) {
    Map lastApplied = (state.gen3LastApplied instanceof Map) ? new LinkedHashMap(state.gen3LastApplied as Map) : [:]
    lastApplied[key] = value
    state.gen3LastApplied = lastApplied
}

private void clearPendingGen3PreferenceWrites(String reason) {
    Map pending = (state.gen3PreferencePending instanceof Map) ? new LinkedHashMap(state.gen3PreferencePending as Map) : [:]
    if (pending) {
        logWarn "Clearing ${pending.size()} pending Gen 3 preference write(s): ${reason}"
        state.gen3PreferencePending = [:]
    }
    state.remove("gen3CountdownSource")
}

void expireGen3PreferenceWrites() {
    clearPendingGen3PreferenceWrites("no confirming device readback arrived within 30 seconds")
}

List<String> configure() {
    checkAndLogVersionDemarcation()
    logInfo "Configuring Gen 3 device (power metering enabled)..."

    List<String> cmds = []

    if (settings.powerRestore != null) {
        cmds += zigbee.writeAttribute(zigbee.ON_OFF_CLUSTER, POWER_RESTORE_ID, DataType.ENUM8, settings.powerRestore as Integer, [:], DELAY_MS)
    }

    cmds += zigbee.configureReporting(zigbee.ON_OFF_CLUSTER, POWER_ON_OFF_ID, DataType.BOOLEAN, 0, 3600, null, [:], DELAY_MS)

    if (supportsPowerMeter()) {
        logDebug "Requesting electrical and metering multipliers/divisors for dynamic reporting configuration..."
        cmds += zigbee.readAttribute(zigbee.ELECTRICAL_MEASUREMENT_CLUSTER, [
            AC_CURRENT_MULTIPLIER_ID, AC_CURRENT_DIVISOR_ID, AC_VOLTAGE_MULTIPLIER_ID,
            AC_VOLTAGE_DIVISOR_ID, AC_POWER_MULTIPLIER_ID, AC_POWER_DIVISOR_ID
        ], [:], DELAY_MS)

        cmds += zigbee.readAttribute(zigbee.METERING_CLUSTER, [
            METERING_DIVISOR_ID, METERING_UNIT_OF_MEASURE_ID, METERING_SUMMATION_FORMATTING_ID
        ], [:], DELAY_MS)
    }

    runIn(5, "refreshScheduled")
    return cmds
}

private void scheduleCoalescedReportingConfig() {
    // One coalesced background batch so electrical and metering configuration
    // do not compete with each other (or with user commands) in the Zigbee queue.
    runIn(1, "deferredReportingConfig", [overwrite: true])
}

void deferredReportingConfig() {
    List<String> cmds = []
    cmds.addAll(checkAndConfigureElectricalReporting())
    cmds.addAll(checkAndConfigureMeteringReporting())
    if (cmds) {
        logDebug "Executing coalesced electrical and metering reporting configuration pass."
        sendHubCommand(new hubitat.device.HubMultiAction(cmds, hubitat.device.Protocol.ZIGBEE))
    }
}

// Retained so a job scheduled by v1.14 or earlier still has a handler if it
// fires after the code update but before the next preference save.
void deferredElectricalReportingConfig() { deferredReportingConfig() }
void deferredMeteringReportingConfig() { deferredReportingConfig() }

private List<String> checkAndConfigureElectricalReporting() {
    List<String> cmds = []
    
    final Long powerMult = state.powerMultiplier as Long
    final Long powerDiv = state.powerDivisor as Long
    final Long currMult = state.currentMultiplier as Long
    final Long currDiv = state.currentDivisor as Long
    final Long voltMult = state.voltageMultiplier as Long
    final Long voltDiv = state.voltageDivisor as Long

    // Require all six scaling values to be present before configuring
    if (powerMult == null || powerDiv == null || currMult == null || currDiv == null || voltMult == null || voltDiv == null) {
        logDebug "Deferred electrical reporting config skipped: Incomplete multiplier/divisor set."
        return []
    }

    if (powerMult > 0 && powerDiv > 0) {
        BigDecimal deltaVal = getSettingBigDecimal("powerDelta")
        if (deltaVal != null && deltaVal > 0) {
            int rawDelta = (deltaVal * powerDiv / powerMult).setScale(0, RoundingMode.HALF_UP).toInteger()
            if (rawDelta < 1) rawDelta = 1
            logDebug "Configuring Active Power reporting: delta=${deltaVal} W -> rawDelta=${rawDelta}"
            cmds += zigbee.configureReporting(zigbee.ELECTRICAL_MEASUREMENT_CLUSTER, ACTIVE_POWER_ID, DataType.INT16, 10, 300, rawDelta, [:], DELAY_MS)
        }
    }

    if (currMult > 0 && currDiv > 0) {
        BigDecimal deltaVal = getSettingBigDecimal("amperageDelta")
        if (deltaVal != null && deltaVal > 0) {
            int rawDelta = (deltaVal * currDiv / currMult).setScale(0, RoundingMode.HALF_UP).toInteger()
            if (rawDelta < 1) rawDelta = 1
            logDebug "Configuring RMS Current reporting: delta=${deltaVal} A -> rawDelta=${rawDelta}"
            cmds += zigbee.configureReporting(zigbee.ELECTRICAL_MEASUREMENT_CLUSTER, RMS_CURRENT_ID, DataType.UINT16, 10, 300, rawDelta, [:], DELAY_MS)
        }
    }

    if (voltMult > 0 && voltDiv > 0) {
        BigDecimal deltaVal = getSettingBigDecimal("voltageDelta")
        if (deltaVal != null && deltaVal > 0) {
            int rawDelta = (deltaVal * voltDiv / voltMult).setScale(0, RoundingMode.HALF_UP).toInteger()
            if (rawDelta < 1) rawDelta = 1
            logDebug "Configuring RMS Voltage reporting: delta=${deltaVal} V -> rawDelta=${rawDelta}"
            cmds += zigbee.configureReporting(zigbee.ELECTRICAL_MEASUREMENT_CLUSTER, RMS_VOLTAGE_ID, DataType.UINT16, 10, 300, rawDelta, [:], DELAY_MS)
        }
    }

    cmds += zigbee.configureReporting(zigbee.ELECTRICAL_MEASUREMENT_CLUSTER, AC_FREQUENCY_ID, DataType.UINT16, 10, 300, 1, [:], DELAY_MS)

    return cmds
}

private List<String> checkAndConfigureMeteringReporting() {
    List<String> cmds = []
    final Long meteringDiv = state.meteringDivisor as Long

    if (meteringDiv != null && meteringDiv > 0) {
        BigDecimal deltaVal = getEnergyDelta()
        if (deltaVal != null && deltaVal > 0) {
            int rawDelta = (deltaVal * meteringDiv).setScale(0, RoundingMode.HALF_UP).toInteger()
            if (rawDelta < 1) rawDelta = 1
            logDebug "Configuring Energy reporting: delta=${deltaVal} kWh -> rawDelta=${rawDelta}"
            cmds += zigbee.configureReporting(zigbee.METERING_CLUSTER, ATTRIBUTE_READING_INFO_SET, DataType.UINT48, 10, 300, rawDelta, [:], DELAY_MS)
        }
    }

    return cmds
}

private void initialize(Boolean isInstall = false) {
    checkAndLogVersionDemarcation()
    
    unschedule()
    state.healthCheckPending = false

    if (device.currentValue("healthStatus") == null) {
        sendEvent(name: "healthStatus", value: "unknown")
    }

    final int interval = settings.HealthCheckInterval != null ? settings.HealthCheckInterval.toInteger() : 480
    if (interval > 0) {
        scheduleHealthCheck("executeHealthCheckScheduled", interval)
    }

    if (isInstall) {
        device.updateSetting("logDebugEnable", [type: "bool", value: true])
        logInfo "Debug logging enabled for 30 minutes."
        runIn(1800, "disableDebugLogging")
    } else if (getSettingBool("logDebugEnable", false)) {
        logInfo "Debug logging active. Automatic turn-off scheduled."
        runIn(1800, "disableDebugLogging", [overwrite: false])
    }
}

/* =========================================================================================
   COMMAND IMPLEMENTATIONS
   ========================================================================================= */

List<String> off() {
    logInfo "Turning off..."
    state.isDigital = true
    return zigbee.off()
}

List<String> on() {
    logInfo "Turning on..."
    state.isDigital = true
    return zigbee.on()
}

List<String> toggle() {
    logInfo "Toggling switch..."
    state.isDigital = true
    return zigbee.command(zigbee.ON_OFF_CLUSTER, 0x02, [:], 0)
}

/**
 * Set the indicator LED brightness immediately (0–100). Always writes, so it
 * can be called repeatedly from rules (e.g. bright by day, dim at night).
 * The preference is updated to match; otherwise the next Save Preferences
 * would push the old preference value back to the device.
 */
List<String> setLedBrightness(level) {
    if (level == null) {
        logWarn "LED brightness command requires a level (0–100)."
        return []
    }
    Integer value
    try {
        BigDecimal requested = new BigDecimal(level.toString())
        value = requested.setScale(0, RoundingMode.HALF_UP).intValue()
        if (requested.compareTo(new BigDecimal(value)) != 0) {
            logInfo "LED brightness ${level} rounded to ${value}."
        }
    } catch (Exception e) {
        logWarn "LED brightness command: unable to parse level '${level}'."
        return []
    }
    if (value < 0 || value > 100) {
        logWarn "LED brightness command: ${value} is outside 0..100; ignoring."
        return []
    }

    device.updateSetting("ledBrightnessSetting", [type: "number", value: value])

    Map pending = (state.gen3PreferencePending instanceof Map) ? new LinkedHashMap(state.gen3PreferencePending as Map) : [:]
    pending["led"] = value
    state.gen3PreferencePending = pending
    runIn(30, "expireGen3PreferenceWrites", [overwrite: true])

    logInfo "Setting Gen 3 LED brightness to ${value}..."
    List<String> cmds = []
    cmds.addAll(zigbee.writeAttribute(zigbee.BASIC_CLUSTER, 0xFF01, DataType.UINT8, value, [mfgCode: 0x1407], DELAY_MS))
    cmds.addAll(zigbee.readAttribute(zigbee.BASIC_CLUSTER, 0xFF01, [mfgCode: 0x1407], DELAY_MS))
    return cmds
}

/**
 * Start (or cancel with 0) a one-shot countdown immediately. Unlike the
 * preferences, these always write, even when the value is unchanged, so they
 * can be called repeatedly from rules. They do not change the preference
 * bookkeeping, so a later preference save will not re-arm the timer.
 */
List<String> setCountdownOff(seconds) {
    return sendGen3CountdownCommand("countdownOff", 0x0001, seconds, "countdown OFF")
}

List<String> setCountdownOn(seconds) {
    return sendGen3CountdownCommand("countdownOn", 0x0002, seconds, "countdown ON")
}

private List<String> sendGen3CountdownCommand(String key, int attr, Object seconds, String label) {
    if (seconds == null) {
        logWarn "Gen 3 ${label} command requires a number of seconds."
        return []
    }
    Integer value
    try {
        BigDecimal requested = new BigDecimal(seconds.toString())
        value = requested.setScale(0, RoundingMode.HALF_UP).intValue()
        if (requested.compareTo(new BigDecimal(value)) != 0) {
            logInfo "Gen 3 ${label}: ${seconds} s rounded to ${value} s."
        }
    } catch (Exception e) {
        logWarn "Gen 3 ${label} command: unable to parse seconds value '${seconds}'."
        return []
    }
    if (value < 0 || value > 65535) {
        logWarn "Gen 3 ${label} command: ${value} s is outside 0..65535; ignoring."
        return []
    }

    Map pending = (state.gen3PreferencePending instanceof Map) ? new LinkedHashMap(state.gen3PreferencePending as Map) : [:]
    pending[key] = value
    state.gen3PreferencePending = pending
    setGen3CountdownSource(key, "command")
    runIn(30, "expireGen3PreferenceWrites", [overwrite: true])

    logInfo value == 0 ? "Cancelling Gen 3 ${label}..." : "Starting Gen 3 ${label}: ${value} s..."
    List<String> cmds = []
    cmds.addAll(zigbee.writeAttribute(0xFF03, attr, DataType.UINT16, value, [mfgCode: 0x1407], DELAY_MS))
    cmds.addAll(zigbee.readAttribute(0xFF03, [attr], [mfgCode: 0x1407], DELAY_MS))
    return cmds
}

private void setGen3CountdownSource(String key, String source) {
    Map sources = (state.gen3CountdownSource instanceof Map) ? new LinkedHashMap(state.gen3CountdownSource as Map) : [:]
    sources[key] = source
    state.gen3CountdownSource = sources
}

private String takeGen3CountdownSource(String key) {
    Map sources = (state.gen3CountdownSource instanceof Map) ? new LinkedHashMap(state.gen3CountdownSource as Map) : [:]
    String source = sources.remove(key)?.toString()
    state.gen3CountdownSource = sources
    return source ?: "preference"
}

void clearDigitalFlag() {
    state.remove("isDigital")
}

/* =========================================================================================
   HEALTH CHECK ROUTINE TEMPLATE
   ========================================================================================= */

List<String> "Health Check"() {
    return executeHealthCheck()
}

void executeHealthCheckScheduled() {
    List<String> cmds = executeHealthCheck()
    if (cmds) sendHubCommand(new hubitat.device.HubMultiAction(cmds, hubitat.device.Protocol.ZIGBEE))
}

private List<String> executeHealthCheck() {
    logDebug "Executing Health Check..."
    state.healthCheckPending = true
    scheduleCommandTimeoutCheck()
    return zigbee.readAttribute(zigbee.BASIC_CLUSTER, HEALTH_CHECK_ATTR_ID, [:], 0)
}

private void initializeHealthCheckPhase() {
    if (state.healthCheckStartHour == null) state.healthCheckStartHour = new Random().nextInt(24)
    if (state.healthCheckStartMinute == null) state.healthCheckStartMinute = new Random().nextInt(60)
}

private void scheduleHealthCheck(String methodToSchedule, int intervalMin) {
    unschedule(methodToSchedule)
    initializeHealthCheckPhase()

    final int h = state.healthCheckStartHour as Integer
    final int m = state.healthCheckStartMinute as Integer

    logDebug "Scheduling Health Check every ${intervalMin} minutes anchored at ${String.format('%02d:%02d', h, m)} daily"

    switch (intervalMin) {
        case 60:
            schedule("0 ${m} * ? * * *", methodToSchedule)
            break
        case 240:
            String h4 = [0, 4, 8, 12, 16, 20].collect { (it + h) % 24 }.sort().join(",")
            schedule("0 ${m} ${h4} ? * * *", methodToSchedule)
            break
        case 480:
            String h8 = [0, 8, 16].collect { (it + h) % 24 }.sort().join(",")
            schedule("0 ${m} ${h8} ? * * *", methodToSchedule)
            break
        case 720:
            String h12 = [0, 12].collect { (it + h) % 24 }.sort().join(",")
            schedule("0 ${m} ${h12} ? * * *", methodToSchedule)
            break
        case 1440:
            schedule("0 ${m} ${h} ? * * *", methodToSchedule)
            break
        default:
            if (intervalMin >= 60) {
                int hours = intervalMin / 60
                schedule("0 ${m} */${hours} ? * * *", methodToSchedule)
            } else {
                schedule("0 */${intervalMin} * ? * * *", methodToSchedule)
            }
            break
    }
}

private void scheduleCommandTimeoutCheck(final int delay = COMMAND_TIMEOUT) {
    runIn(delay, "deviceCommandTimeout", [overwrite: true])
}

void deviceCommandTimeout() {
    logWarn "Health Check failed: No response received within ${COMMAND_TIMEOUT} seconds (device offline?)"
    state.healthCheckPending = false
    updateAttribute("healthStatus", "offline")
}

/* =========================================================================================
   ZIGBEE MESSAGE PARSING
   ========================================================================================= */

void refreshScheduled() {
    List<String> cmds = refresh()
    if (cmds) sendHubCommand(new hubitat.device.HubMultiAction(cmds, hubitat.device.Protocol.ZIGBEE))
}

List<String> refresh() {
    logDebug "Executing refresh()..."
    List<String> cmds = []

    cmds += zigbee.readAttribute(zigbee.BASIC_CLUSTER, FIRMWARE_VERSION_ID, [:], DELAY_MS)

    // Third Reality Gen 3 manufacturer-specific feature readback.
    // Manufacturer code 0x1407 is required for these proprietary attributes.
    cmds += zigbee.readAttribute(zigbee.BASIC_CLUSTER, 0xFF01, [mfgCode: 0x1407], DELAY_MS)
    cmds += zigbee.readAttribute(0xFF03, [0x0001, 0x0002, 0x0040, 0x0041, 0x0050], [mfgCode: 0x1407], DELAY_MS)

    cmds += zigbee.readAttribute(zigbee.ON_OFF_CLUSTER, POWER_RESTORE_ID, [:], DELAY_MS)
    cmds += zigbee.readAttribute(zigbee.ON_OFF_CLUSTER, POWER_ON_OFF_ID, [:], DELAY_MS)

    if (supportsPowerMeter()) {
        logDebug "Requesting electrical measurement and metering cluster attributes..."
        cmds += zigbee.readAttribute(zigbee.ELECTRICAL_MEASUREMENT_CLUSTER, [
            AC_CURRENT_MULTIPLIER_ID, AC_CURRENT_DIVISOR_ID, AC_VOLTAGE_MULTIPLIER_ID,
            AC_VOLTAGE_DIVISOR_ID, AC_POWER_MULTIPLIER_ID, AC_POWER_DIVISOR_ID
        ], [:], DELAY_MS)

        cmds += zigbee.readAttribute(zigbee.METERING_CLUSTER, [
            METERING_DIVISOR_ID, METERING_UNIT_OF_MEASURE_ID, METERING_SUMMATION_FORMATTING_ID
        ], [:], DELAY_MS)

        cmds += zigbee.readAttribute(zigbee.ELECTRICAL_MEASUREMENT_CLUSTER, [
            AC_FREQUENCY_ID, RMS_CURRENT_ID, RMS_VOLTAGE_ID, ACTIVE_POWER_ID, POWER_FACTOR_ID
        ], [:], DELAY_MS)

        cmds += zigbee.readAttribute(zigbee.METERING_CLUSTER, ATTRIBUTE_READING_INFO_SET, [:], DELAY_MS)
    } else {
        logDebug "Non-power meter model detected: Skipping power and metering cluster reads."
    }

    // Reporting-configuration diagnostic reads are intentionally not appended
    // here (author's v1.5.4). With debug on (automatic for 30 minutes after
    // install) they added six extra exchanges to every refresh, including the
    // one that follows each preference save, and could delay user commands.
    return cmds
}

List<String> updateFirmware() {
    logInfo "Checking for firmware updates..."
    return zigbee.updateFirmware()
}

void parse(final String description) {
    logDebug "Raw description -> ${description}"
    final Map descMap = zigbee.parseDescriptionAsMap(description)
    if (!descMap) return

    if (descMap.profileId == "0000") {
        parseZdoClusters(descMap)
        return
    }

    // Third Reality Gen 3 manufacturer-cluster messages must be handled
    // before the generic ZCL response handler. Hubitat's parsed map does not
    // reliably populate isClusterSpecific/command for this device's FF03 reply.
    // Cluster ID is the reliable discriminator; the decoder validates the raw
    // frame and returns false for any unrecognized FF03 payload.
    if (descMap.clusterInt != null && (descMap.clusterInt as Integer) == 0xFF03) {
        // Hubitat renders manufacturer-specific ZCL Write Attributes responses
        // as catchall frames (command 0x04), not as read-attribute records.
        // The status byte is the first item in descMap.data: 0x00 = success.
        // These acknowledgements must not be sent to the FF03 read-response decoder.
        if (description?.startsWith("catchall:") && descMap.command == "04" && descMap.manufacturerId == "1407") {
            String writeStatus = (descMap.data instanceof List && descMap.data.size() > 0) ? descMap.data[0]?.toString()?.toUpperCase() : null
            if (writeStatus == "00") {
                logDebug "Gen 3 FF03 manufacturer-specific write acknowledged successfully."
            } else if (writeStatus != null) {
                logWarn "Gen 3 FF03 manufacturer-specific write failed with status 0x${writeStatus}."
                clearPendingGen3PreferenceWrites("device rejected a manufacturer-specific write")
            } else {
                logWarn "Gen 3 FF03 manufacturer-specific write response had no status byte: ${description}"
                clearPendingGen3PreferenceWrites("write acknowledgement could not be decoded")
            }
            return
        }

        if (!parseGen3ManufacturerResponse(description)) {
            logWarn "Unable to decode Gen 3 FF03 manufacturer response: ${description}"
        }
        return
    }

    if (descMap.isClusterSpecific == false) {
        // Hubitat may expose a Basic-cluster Read Attributes response with
        // attrInt/value already decoded. Route that value through the Basic
        // parser so LED brightness readback can confirm a pending write.
        if (descMap.clusterInt != null &&
            (descMap.clusterInt as Integer) == zigbee.BASIC_CLUSTER &&
            descMap.command == "01" && descMap.attrInt != null && descMap.value != null) {
            parseBasicCluster(descMap)
        }
        parseGeneralCommandResponse(descMap)
        return
    }

    if (descMap.clusterInt == null) return
    logTrace "Zigbee cluster message: ${clusterLookup(descMap.clusterInt)}${descMap.attrId ? " attr 0x${descMap.attrId} (val ${descMap.value})" : ''}"

    switch (descMap.clusterInt as Integer) {
        case zigbee.BASIC_CLUSTER:
            parseBasicCluster(descMap)
            descMap.remove("additionalAttrs")?.each { final Map map -> parseBasicCluster(descMap + map) }
            break
        case zigbee.ELECTRICAL_MEASUREMENT_CLUSTER:
            if (!supportsPowerMeter()) {
                logTrace "Ignoring Electrical Measurement cluster message for non-power meter device model."
                break
            }
            parseElectricalMeasureCluster(descMap)
            descMap.remove("additionalAttrs")?.each { final Map map -> parseElectricalMeasureCluster(descMap + map) }
            break
        case zigbee.METERING_CLUSTER:
            if (!supportsPowerMeter()) {
                logTrace "Ignoring Metering cluster message for non-power meter device model."
                break
            }
            parseMeteringCluster(descMap)
            descMap.remove("additionalAttrs")?.each { final Map map -> parseMeteringCluster(descMap + map) }
            break
        case zigbee.ON_OFF_CLUSTER:
            parseOnOffCluster(descMap)
            descMap.remove("additionalAttrs")?.each { final Map map -> parseOnOffCluster(descMap + map) }
            break
        case 0xFF03:
            // Third Reality returns several FF03 attributes in one Read Attributes
            // response. Hubitat's standard map parser exposes the first record and
            // may leave the remaining records in the value tail, so decode the
            // complete raw response before falling back to the parsed first record.
            if (!parseGen3ManufacturerResponse(description)) {
                parseGen3ManufacturerCluster(descMap)
                descMap.remove("additionalAttrs")?.each { final Map map -> parseGen3ManufacturerCluster(descMap + map) }
            }
            break
        default:
            logDebug "Unknown cluster message: ${descMap}"
            break
    }
}

void parseBasicCluster(final Map descMap) {
    if (descMap.attrInt == null) return
    switch (descMap.attrInt as Integer) {
        case HEALTH_CHECK_ATTR_ID:
            if (state.healthCheckPending == true) {
                logInfo "Health Check complete (online)"
                state.healthCheckPending = false
                unschedule("deviceCommandTimeout")
            } else {
                logTrace "Health Check response received from cluster 0x0000"
            }
            sendEvent(name: "healthStatus", value: "online", isStateChange: false)
            break
        case FIRMWARE_VERSION_ID:
            final String versionStr = descMap.value ?: "unknown"
            logDebug "Device firmware version is ${versionStr}"
            updateDataValue("softwareBuild", versionStr)
            break
        case 0x0001: // Application Version
            final Integer appVersion = hexStrToUnsignedInt(descMap.value)
            updateAttribute("applicationVersion", appVersion, null, "physical", "debug", "Application Version")
            updateDataValue("applicationVersion", appVersion.toString())
            break
        case 0x0004: // Manufacturer Name
            updateDataValue("manufacturer", descMap.value?.toString())
            logDebug "Manufacturer identified as ${descMap.value}"
            break
        case 0x0005: // Model Identifier
            updateDataValue("modelIdentifier", descMap.value?.toString())
            logDebug "Model identifier confirmed as ${descMap.value}"
            break
        case 0x0010: // Location Description: optional Basic metadata; Hubitat rooms cover this.
            logTrace "Ignoring optional Basic-cluster Location Description."
            break
        case 0xFF01: // Third Reality Gen 3 LED brightness (manufacturer-specific Basic attribute)
            if (descMap.value != null) {
                final Integer brightness = hexStrToUnsignedInt(descMap.value)
                if (brightness >= 0 && brightness <= 100) {
                    updateAttribute("ledBrightnessPercentage", brightness, null, "physical", "debug", "LED Brightness Percentage")
                    confirmGen3PreferenceValue("led", brightness, "LED brightness")
                } else {
                    logWarn "Gen 3 LED brightness outside expected range: ${descMap.value}"
                }
            }
            break
        default:
            logWarn "Unknown Basic cluster attribute 0x${descMap.attrId} (val ${descMap.value})"
            break
    }
}

private boolean updateStateIfChanged(String key, Object newValue) {
    if (state[key] != newValue) {
        state[key] = newValue
        return true
    }
    return false
}


/**
 * Decode the complete Third Reality Gen 3 FF03 Read Attributes response.
 * The device packs multiple attribute records into one ZCL response:
 * attrId(2), dataType(1), value(variable). Attribute IDs and values are
 * little-endian. This parser decodes supported values and confirms pending preference writes; unknown data types are ignored.
 */
private boolean parseGen3ManufacturerResponse(final String description) {
    if (!description) return false
    def matcher = (description =~ /(?i)raw:\s*([0-9a-f]+)/)
    if (!matcher.find()) return false

    String raw = matcher.group(1).toUpperCase()
    // Hubitat's raw read-attribute representation is: short address,
    // endpoint, cluster, length, then one or more attrId/type/value records.
    // It omits the ZCL command and status bytes in this rendered form.
    if (raw.length() < 16 || raw.substring(6, 10) != "FF03") return false

    int pos = 12
    int decoded = 0

    // The first record is normalized by Hubitat as attrId/type/value.
    if (pos + 8 > raw.length()) return false
    int firstAttr = hexStrToUnsignedInt(raw.substring(pos + 2, pos + 4) + raw.substring(pos, pos + 2))
    pos += 4
    int firstType = hexStrToUnsignedInt(raw.substring(pos, pos + 2))
    pos += 2
    int firstBytes = gen3ZclTypeLength(firstType)
    if (firstBytes <= 0 || pos + firstBytes * 2 > raw.length()) return false
    String firstValue = raw.substring(pos, pos + firstBytes * 2)
    pos += firstBytes * 2
    String firstLittleEndian = (0..<firstBytes).collect { int i -> firstValue.substring(i * 2, i * 2 + 2) }.reverse().join()
    parseGen3ManufacturerValue(firstAttr, firstType, firstLittleEndian)
    decoded++

    // Remaining records retain their ZCL status byte: attrId/status/type/value.
    while (pos + 8 <= raw.length()) {
        int attr = hexStrToUnsignedInt(raw.substring(pos + 2, pos + 4) + raw.substring(pos, pos + 2))
        int status = hexStrToUnsignedInt(raw.substring(pos + 4, pos + 6))
        pos += 6
        if (status != 0) {
            logDebug "Gen 3 FF03 attribute 0x${String.format('%04X', attr)} returned status 0x${String.format('%02X', status)}"
            continue
        }
        int dataType = hexStrToUnsignedInt(raw.substring(pos, pos + 2))
        pos += 2
        int byteCount = gen3ZclTypeLength(dataType)
        if (byteCount <= 0) {
            logWarn "Unsupported Gen 3 FF03 data type 0x${String.format('%02X', dataType)} for attribute 0x${String.format('%04X', attr)}; remaining response skipped."
            return decoded > 0
        }
        int chars = byteCount * 2
        if (pos + chars > raw.length()) break
        String valueHex = raw.substring(pos, pos + chars)
        pos += chars
        String littleEndianValue = (0..<byteCount).collect { int i -> valueHex.substring(i * 2, i * 2 + 2) }.reverse().join()
        parseGen3ManufacturerValue(attr, dataType, littleEndianValue)
        decoded++
    }
    return decoded > 0
}

private int gen3ZclTypeLength(final int dataType) {
    switch (dataType) {
        case 0x20: return 1 // UINT8
        case 0x21: return 2 // UINT16
        case 0x22: return 3 // UINT24
        case 0x23: return 4 // UINT32
        default: return 0
    }
}

/** Decode one already-framed Gen 3 manufacturer-specific attribute. */
private void parseGen3ManufacturerCluster(final Map descMap) {
    if (descMap.attrInt == null || descMap.value == null || descMap.value == "FFFF") return
    parseGen3ManufacturerValue(descMap.attrInt as Integer, descMap.encoding != null ? hexStrToUnsignedInt(descMap.encoding.toString()) : 0, descMap.value.toString())
}

private void parseGen3ManufacturerValue(final int attr, final int dataType, final String valueHex) {
    if (valueHex == null || valueHex.length() == 0 || valueHex == "FFFF") return
    final long value = hexStrToUnsignedInt(valueHex)
    switch (attr) {
        case 0x0001: // Countdown to turn OFF, seconds
            updateAttribute("countdownOff", value, "s", "physical", "debug", "Countdown to OFF")
            confirmGen3PreferenceValue("countdownOff", value, "countdown OFF")
            break
        case 0x0002: // Countdown to turn ON, seconds
            updateAttribute("countdownOn", value, "s", "physical", "debug", "Countdown to ON")
            confirmGen3PreferenceValue("countdownOn", value, "countdown ON")
            break
        case 0x0040: // Power-rise threshold, watts
            updateAttribute("powerRiseThreshold", value, "W", "physical", "debug", "Power Rise Threshold")
            confirmGen3PreferenceValue("powerRise", value, "power-rise threshold")
            break
        case 0x0041: // Power-drop threshold, watts
            updateAttribute("powerDropThreshold", value, "W", "physical", "debug", "Power Drop Threshold")
            confirmGen3PreferenceValue("powerDrop", value, "power-drop threshold")
            break
        case 0x0050: // Metering-only mode
            if (value == 0 || value == 1) {
                updateAttribute("meteringOnlyMode", value == 1 ? "on" : "off", null, "physical", "debug", "Metering Only Mode")
                confirmGen3PreferenceValue("meteringOnly", value, "Metering Only Mode")
            } else {
                logWarn "Unexpected Gen 3 metering-only mode value: ${valueHex}"
            }
            break
        case 0x0000:
            // Reset Total Energy is an action, not a readable telemetry value.
            logDebug "Gen 3 Reset Total Energy attribute observed; no action taken."
            break
        default:
            logDebug "Unmapped Gen 3 manufacturer attribute 0x${String.format('%04X', attr)} (type 0x${String.format('%02X', dataType)}, value ${valueHex})"
            break
    }
}

void parseElectricalMeasureCluster(final Map descMap) {
    if (descMap.attrInt == null || descMap.value == null || descMap.value == "FFFF") return
    final long value = hexStrToUnsignedInt(descMap.value)
    boolean valueChanged = false

    switch (descMap.attrInt as Integer) {
        case AC_CURRENT_MULTIPLIER_ID: valueChanged = updateStateIfChanged("currentMultiplier", value); break
        case AC_CURRENT_DIVISOR_ID:    valueChanged = updateStateIfChanged("currentDivisor", value); break
        case AC_POWER_MULTIPLIER_ID:   valueChanged = updateStateIfChanged("powerMultiplier", value); break
        case AC_POWER_DIVISOR_ID:      valueChanged = updateStateIfChanged("powerDivisor", value); break
        case AC_VOLTAGE_MULTIPLIER_ID: valueChanged = updateStateIfChanged("voltageMultiplier", value); break
        case AC_VOLTAGE_DIVISOR_ID:    valueChanged = updateStateIfChanged("voltageDivisor", value); break
        case AC_FREQUENCY_ID:
            updateAttribute("frequency", value, "Hz", "physical", "debug")
            break
        case RMS_CURRENT_ID:
            handleRmsCurrentValue(value)
            break
        case ACTIVE_POWER_ID:
            handleActivePowerValue(value)
            break
        case RMS_VOLTAGE_ID:
            handleRmsVoltageValue(value)
            break
        case POWER_FACTOR_ID:
            // ZCL PowerFactor (0x0510) is a signed INT8 percentage (-100..100).
            // The value arrives as unsigned, so restore two's complement.
            // Once the plug reports it, the calculated fallback is no longer used.
            final long signedPowerFactor = value > 127 ? value - 256 : value
            final BigDecimal reportedFactor = (signedPowerFactor / 100G).setScale(2, RoundingMode.HALF_UP)
            state.reportedPowerFactor = true
            updateAttribute("powerFactor", reportedFactor, null, "physical", "debug", "Power Factor")
            break
        default:
            logWarn "Unknown Electrical Measurement cluster attribute 0x${descMap.attrId} (val ${descMap.value})"
            break
    }

    if (valueChanged) {
        scheduleCoalescedReportingConfig()
    }
}

void handleRmsCurrentValue(final long value) {
    final Long multiplier = state.currentMultiplier as Long
    final Long divisor = state.currentDivisor as Long
    
    if (multiplier != null && divisor != null && multiplier > 0 && divisor > 0) {
        final BigDecimal currentValue = device.currentValue("amperage") as BigDecimal
        BigDecimal result = value * multiplier / divisor
        result = result.setScale(1, RoundingMode.HALF_UP)
        
        final BigDecimal inputDelta = getSettingBigDecimal("amperageDelta")
        if (isDelta(result, currentValue, inputDelta)) {
            updateAttribute("amperage", result, "A", "physical", "debug")
            updatePowerFactor() 
        }
    }
}

void handleActivePowerValue(final long value) {
    final Long multiplier = state.powerMultiplier as Long
    final Long divisor = state.powerDivisor as Long
    
    if (multiplier != null && divisor != null && multiplier > 0 && divisor > 0) {
        final BigDecimal currentValue = device.currentValue("power") as BigDecimal
        BigDecimal result = (int)value * multiplier / divisor
        result = result.setScale(1, RoundingMode.HALF_UP)
        
        final BigDecimal inputDelta = getSettingBigDecimal("powerDelta")
        if (isDelta(result, currentValue, inputDelta)) {
            updateAttribute("power", result, "W", "physical", "debug")
            updatePowerFactor()
        }
    }
}

void handleRmsVoltageValue(final long value) {
    final Long multiplier = state.voltageMultiplier as Long
    final Long divisor = state.voltageDivisor as Long
    
    if (multiplier != null && divisor != null && multiplier > 0 && divisor > 0) {
        final BigDecimal currentValue = device.currentValue("voltage") as BigDecimal
        BigDecimal result = value * multiplier / divisor
        result = result.setScale(0, RoundingMode.HALF_UP)
        
        final BigDecimal inputDelta = getSettingBigDecimal("voltageDelta")
        if (isDelta(result, currentValue, inputDelta)) {
            updateAttribute("voltage", result, "V", "physical", "debug")
            updatePowerFactor()
        }
    }
}

void parseGeneralCommandResponse(final Map descMap) {
    if (!descMap.command) return
    final int commandId = hexStrToUnsignedInt(descMap.command)
    switch (commandId) {
        case 0x01: parseReadAttributeResponse(descMap); break
        case 0x04: parseWriteAttributeResponse(descMap); break
        case 0x07:
            if (!(descMap.data instanceof List) || descMap.data.isEmpty()) return
            final String status = ((List)descMap.data).first()
            final int statusCode = hexStrToUnsignedInt(status)
            final String statusName = ZigbeeStatusEnum[statusCode] ?: "0x${status}"
            if (statusCode > 0x00) logWarn "Configure reporting error: ${statusName}${descMap.data}"
            else logTrace "Configure reporting response: ${statusName}${descMap.data}"
            break
        case 0x09: parseReadReportingConfigResponse(descMap); break
        case 0x0B: parseDefaultCommandResponse(descMap); break
        default:
            final String commandName = ZigbeeGeneralCommandEnum[commandId] ?: "UNKNOWN_COMMAND (0x${descMap.command})"
            final String status = descMap.data instanceof List ? ((List)descMap.data).last() : descMap.data
            final int statusCode = hexStrToUnsignedInt(status)
            final String statusName = ZigbeeStatusEnum[statusCode] ?: "0x${status}"
            if (statusCode > 0x00) logWarn "${commandName} ${clusterLookup(descMap.clusterInt)} error:${statusName}"
            else logTrace "${commandName} ${clusterLookup(descMap.clusterInt)}:${descMap.data}"
            break
    }
}

void parseDefaultCommandResponse(final Map descMap) {
    if (!(descMap.data instanceof List) || ((List)descMap.data).size() < 2) return
    final List<String> data = descMap.data as List<String>
    final String commandId = data[0]
    final int statusCode = hexStrToUnsignedInt(data[1])
    final String status = ZigbeeStatusEnum[statusCode] ?: "0x${data[1]}"
    if (statusCode > 0x00) logWarn "${clusterLookup(descMap.clusterInt)} command 0x${commandId} error:${status}"
    else logTrace "${clusterLookup(descMap.clusterInt)} command 0x${commandId} response:${status}"
}

void parseMeteringCluster(final Map descMap) {
    if (descMap.attrInt == null || descMap.value == null || descMap.value == "FFFF") return
    final long value = hexStrToUnsignedInt(descMap.value)
    boolean valueChanged = false

    switch (descMap.attrInt as Integer) {
        case ATTRIBUTE_READING_INFO_SET:
            final Long divisor = state.meteringDivisor as Long
            final BigDecimal currentValue = device.currentValue("energy") as BigDecimal
            
            if (divisor != null && divisor > 0) {
                BigDecimal result = value / divisor
                result = result.setScale(3, RoundingMode.HALF_UP)
                final String unit = state.meteringUnit == 0 ? "kWh" : ""
                final BigDecimal inputDelta = getEnergyDelta()
                if (isDelta(result, currentValue, inputDelta)) {
                    updateAttribute("energy", result, unit, "physical", "debug")
                }
            }
            break
        case METERING_DIVISOR_ID:          valueChanged = updateStateIfChanged("meteringDivisor", value); break
        case METERING_UNIT_OF_MEASURE_ID:  updateStateIfChanged("meteringUnit", value); break
        case METERING_SUMMATION_FORMATTING_ID: break
        default:
            logWarn "Unknown Metering cluster attribute 0x${descMap.attrId} (val${descMap.value})"
            break
    }

    if (valueChanged) {
        scheduleCoalescedReportingConfig()
    }
}

void parseReadAttributeResponse(final Map descMap) {
    if (!(descMap.data instanceof List) || ((List)descMap.data).size() < 3) return
    final List<String> data = descMap.data as List<String>
    final String attribute = data[1] + data[0]
    final int statusCode = hexStrToUnsignedInt(data[2])
    final String status = ZigbeeStatusEnum[statusCode] ?: "0x${data}"
    if (statusCode > 0x00) logWarn "Read ${clusterLookup(descMap.clusterInt)} attr 0x${attribute} error:${status}"
    else logTrace "Read ${clusterLookup(descMap.clusterInt)} attr 0x${attribute} response:${status}"
}

void parseReadReportingConfigResponse(final Map descMap) {
    if (!(descMap.data instanceof List) || ((List)descMap.data).isEmpty()) return
    final List<String> data = descMap.data as List<String>
    final String status = data.first()
    final int statusCode = hexStrToUnsignedInt(status)
    final String statusName = ZigbeeStatusEnum[statusCode] ?: "0x${status}"
    if (statusCode == 0x8B) {
        // ZCL NOT_FOUND: the device has no reporting record for this attribute.
        // This is an expected response when a device exposes the measurement
        // attribute but does not retain a reporting configuration for it.
        final String attribute = data.size() >= 4 ? "0x${data[3]}${data[2]}" : "unknown"
        logDebug "Reporting configuration not found [attr: ${attribute}; raw response: ${descMap.data}]"
        return
    }
    if (statusCode > 0x00) {
        logWarn "Read reporting config failed: ${statusName} (raw response: ${descMap.data})"
        return
    }
    if (data.size() < 9) {
        logWarn "Read reporting config response incomplete: ${descMap.data}"
        return
    }
    if (data[1] != "00") return

    final String attribute = "0x" + data[3] + data[2]
    final int dataType = hexStrToUnsignedInt(data[4])
    final int minReportingInterval = hexStrToUnsignedInt(data[6] + data[5])
    final int maxReportingInterval = hexStrToUnsignedInt(data[8] + data[7])
    Integer reportableChange = null
    
    if (!DataType.isDiscrete(dataType)) {
        final int start = DataType.getLength(dataType) + 8
        final int dataLen = DataType.getLength(dataType)
        final int end = start + (dataLen * 2) - 1
        if (data.size() > end) {
            reportableChange = hexStrToUnsignedInt(data[start..end].join())
        }
    }
    logDebug "Zigbee reporting config verified [attr: ${attribute}, dataType: ${dataType}, min:${minReportingInterval}s, max: ${maxReportingInterval}s, change:${reportableChange}]"
}

void parseWriteAttributeResponse(final Map descMap) {
    final String data = descMap.data instanceof List ? ((List)descMap.data).first() : descMap.data
    if (data == null) return
    final int statusCode = hexStrToUnsignedInt(data)
    final String statusName = ZigbeeStatusEnum[statusCode] ?: "0x${data}"
    if (statusCode > 0x00) logWarn "Write ${clusterLookup(descMap.clusterInt)} attribute error:${statusName}"
    else logTrace "Write ${clusterLookup(descMap.clusterInt)} attribute response:${statusName}"
}

void parseOnOffCluster(final Map descMap) {
    if (descMap.attrInt == null) return
    switch (descMap.attrInt as Integer) {
        case POWER_ON_OFF_ID:
            final String type = (state.isDigital == true) ? "digital" : "physical"
            if (state.isDigital == true) {
                runIn(1, "clearDigitalFlag", [overwrite: true])
            }
            
            final Boolean isOn = (descMap.value == "01")
            updateAttribute("switch", isOn ? "on" : "off", null, type, "info")
            break
            
        case POWER_RESTORE_ID:
            final Map<Integer, String> options = PowerRestoreOpts.options as Map<Integer, String>
            final Integer value = hexStrToUnsignedInt(descMap.value)
            final String valStr = value.toString()
            
            logDebug "Power restore mode is '${options[value]}' (0x${descMap.value})"
            
            if (settings.powerRestore?.toString() != valStr) {
                device.updateSetting("powerRestore", valStr)
            }
            break
            
        default:
            logWarn "Unknown On/Off cluster attribute: ${descMap}"
            break
    }
}

void parseZdoClusters(final Map descMap) {
    if (!(descMap.data instanceof List) || ((List)descMap.data).isEmpty()) return
    final Integer clusterId = descMap.clusterInt as Integer
    final String clusterName = ZdoClusterEnum[clusterId] ?: "UNKNOWN_CLUSTER (0x${descMap.clusterId})"

    if (clusterId >= 0x8000 && descMap.data.size() >= 2) {
        final String statusHex = ((List)descMap.data)[1]
        final Integer statusCode = hexStrToUnsignedInt(statusHex)
        final String statusName = ZigbeeStatusEnum[statusCode] ?: "0x${statusHex}"
        if (statusCode > 0x00) logWarn "ZDO ${clusterName} error:${statusName}"
        else logTrace "ZDO ${clusterName} success:${descMap.data}"
    } else {
        logTrace "ZDO ${clusterName} received:${descMap.data}"
    }
}

/* =========================================================================================
   MASTER UTILITY ROUTINES & LOGGING ENGINE
   ========================================================================================= */

void resetDriver() {
    logInfo "Starting full driver reset..."
    
    Object savedHour = state.healthCheckStartHour
    Object savedMinute = state.healthCheckStartMinute
    // Preserve applied countdown values so a driver reset does not re-arm timers.
    Object savedLastApplied = (state.gen3LastApplied instanceof Map) ? new LinkedHashMap(state.gen3LastApplied as Map) : null

    clearAllSchedules()
    clearAllAttributes()
    clearAllDriverStates()

    if (savedHour != null) state.healthCheckStartHour = savedHour
    if (savedMinute != null) state.healthCheckStartMinute = savedMinute
    if (savedLastApplied != null) state.gen3LastApplied = savedLastApplied

    initialize(false)
    runIn(5, "refreshScheduled")
    runIn(10, "reconcileGen3Preferences")
    logInfo "Driver reset process completed and re-initialized."
}

void reconcileGen3Preferences() {
    applyGen3PreferenceSettings()
}

void clearAllDriverStates() {
    logInfo "Clearing all driver states..."
    state.clear()
    logInfo "All states have been cleared."
}

void clearAllAttributes() {
    logInfo "Clearing all attributes..."
    device.supportedAttributes*.name.each { String attrName -> 
        if (attrName) device.deleteCurrentState(attrName) 
    }
    logInfo "All attributes have been cleared."
}

void clearAllSchedules() {
    logInfo "Clearing all scheduled jobs (including orphaned schedules)..."
    unschedule()
    logInfo "All scheduled jobs have been successfully cleared."
}

private void updateAttribute(final String attribute, final Object value, final String unit = null, final String type = null, final String logLevel = "info", final String customLabel = null) {
    final String valStr = value?.toString()
    final String currentVal = device.currentValue(attribute)?.toString()

    if (currentVal != valStr) {
        final String label = customLabel ?: attribute
        final String descriptionText = "${device.displayName} - ${label} is now ${value}${unit ? ' ' + unit : ''}"
        logMessage(logLevel, descriptionText)
        sendEvent(name: attribute, value: value, unit: unit, type: type, isStateChange: true, descriptionText: descriptionText)
    }

    // Formatted "<value> <unit>" companion attributes for dashboard tiles,
    // matching jshimota's Gen 3 Dual Plug driver (powerUnit, energyUnit, ...).
    final String unitSymbol = UNIT_ATTRIBUTE_SYMBOLS[attribute]
    if (unitSymbol != null && value != null) {
        final String unitAttribute = "${attribute}Unit"
        final String formattedValue = "${value} ${unitSymbol}"
        if (device.currentValue(unitAttribute)?.toString() != formattedValue) {
            sendEvent(name: unitAttribute, value: formattedValue, isStateChange: true)
        }
    }
}

private void updatePowerFactor() {
    // A native 0x0510 report is authoritative; calculate only until one arrives.
    if (state.reportedPowerFactor == true) return
    final Object rawVoltage = device.currentValue("voltage")
    final Object rawCurrent = device.currentValue("amperage")
    final Object rawPower = device.currentValue("power")

    if (rawVoltage != null && rawCurrent != null && rawPower != null) {
        final BigDecimal rmsVoltage = rawVoltage as BigDecimal
        final BigDecimal rmsCurrent = rawCurrent as BigDecimal
        final BigDecimal activePower = rawPower as BigDecimal
        
        if (rmsVoltage > 0 && rmsCurrent > 0) { 
            BigDecimal powerFactor = calculatePowerFactor(rmsVoltage, rmsCurrent, activePower)
            if (powerFactor < -1) powerFactor = -1
            if (powerFactor > 1) powerFactor = 1
            updateAttribute("powerFactor", powerFactor.setScale(1, RoundingMode.HALF_UP), null, "digital", "debug")
        }
    }
}

private static BigDecimal calculatePowerFactor(final BigDecimal rmsVoltage, final BigDecimal rmsCurrent, final BigDecimal activePower) {
    return activePower / (rmsVoltage * rmsCurrent)
}

private boolean isDelta(final BigDecimal value, final BigDecimal previousValue, final BigDecimal minimumChange) {
    if (previousValue == null || minimumChange == null || minimumChange <= 0) return true
    boolean result = (value - previousValue).abs() >= minimumChange
    logDebug "isDelta(value: ${value}, prev:${previousValue}, min: ${minimumChange}) =${result}"
    return result
}

private String clusterLookup(final Object cluster) {
    return zigbee.clusterLookup(cluster.toInteger()) ?: "private cluster 0x${intToHexStr(cluster.toInteger())}"
}

void disableDebugLogging() {
    if (getSettingBool("logDebugEnable", false)) {
        logWarn "30 minutes have elapsed. Automatically disabling debug logging."
        device.updateSetting("logDebugEnable", [type: "bool", value: false])
    }
}

private void logMessage(String level, String msg) {
    String lowerLevel = level?.toLowerCase() ?: "info"
    String devName = device.displayName ?: "Device Driver"
    String settingKey = "log${lowerLevel.capitalize()}Enable"
    Boolean defaultEnabled = (lowerLevel in ["info", "warn", "error"])

    if (getSettingBool(settingKey, defaultEnabled)) {
        log."${lowerLevel}" "${devName}:${msg}"
    }
}

private void logInfo(String msg)  { logMessage("info", msg) }
private void logDebug(String msg) { logMessage("debug", msg) }
private void logTrace(String msg) { logMessage("trace", msg) }
private void logWarn(String msg)  { logMessage("warn", msg) }
private void logError(String msg) { logMessage("error", msg) }

private Boolean getSettingBool(String key, Boolean defaultVal = false) {
    return settings[key] != null ? settings[key] as Boolean : defaultVal
}

// Device Model & Attribute Constants
// Gen 3 proprietary feature discovery is intentionally deferred. See
// TR_Gen3_Outlet_README.txt for the verification backlog and dual-outlet notes.

@Field static final int AC_CURRENT_DIVISOR_ID = 0x0603
@Field static final int AC_CURRENT_MULTIPLIER_ID = 0x0602
@Field static final int AC_FREQUENCY_ID = 0x0300
@Field static final int AC_POWER_DIVISOR_ID = 0x0605
@Field static final int AC_POWER_MULTIPLIER_ID = 0x0604
@Field static final int AC_VOLTAGE_DIVISOR_ID = 0x0601
@Field static final int AC_VOLTAGE_MULTIPLIER_ID = 0x0600
@Field static final int ACTIVE_POWER_ID = 0x050B
@Field static final int ATTRIBUTE_READING_INFO_SET = 0x0000
@Field static final int FIRMWARE_VERSION_ID = 0x4000
@Field static final int HEALTH_CHECK_ATTR_ID = 0x0000
@Field static final int POWER_ON_OFF_ID = 0x0000
@Field static final int POWER_FACTOR_ID = 0x0510
@Field static final int POWER_RESTORE_ID = 0x4003
@Field static final int RMS_CURRENT_ID = 0x0508
@Field static final int RMS_VOLTAGE_ID = 0x0505
@Field static final int METERING_UNIT_OF_MEASURE_ID = 0x0300
@Field static final int METERING_DIVISOR_ID = 0x0302
@Field static final int METERING_SUMMATION_FORMATTING_ID = 0x0303

@Field static final Map<String, String> UNIT_ATTRIBUTE_SYMBOLS = [
    power: "W", energy: "kWh", amperage: "A", voltage: "V", frequency: "Hz"
]

@Field static final Map PowerRestoreOpts = [
    defaultValue: 0xFF,
    options: [ 0x00: "Off", 0x01: "On", 0x02: "Toggle", 0xFF: "Last State" ]
]

@Field static final Map HealthCheckIntervalOpts = [
    defaultValue: 480,
    options: [ 60: "Every Hour", 240: "Every 4 Hours", 480: "Every 8 Hours", 720: "Every 12 Hours", 1440: "Every 24 Hours", 0: "Disabled" ]
]

@Field static final int COMMAND_TIMEOUT = 10
@Field static final int DELAY_MS = 200

@Field static final Map<Integer, String> ZigbeeStatusEnum = [
    0x00: "Success", 0x01: "Failure", 0x02: "Not Authorized", 0x80: "Malformed Command",
    0x81: "Unsupported COMMAND", 0x85: "Invalid Field", 0x86: "Unsupported Attribute",
    0x87: "Invalid Value", 0x88: "Read Only", 0x89: "Insufficient Space", 0x8A: "Duplicate Exists",
    0x8B: "Not Found", 0x8C: "Unreportable Attribute", 0x8D: "Invalid Data Type",
    0x8E: "Invalid Selector", 0x94: "Time out", 0x9A: "Notification Pending", 0xC3: "Unsupported Cluster"
]

@Field static final Map<Integer, String> ZdoClusterEnum = [
    0x0006: "Match Descriptor Request", 0x0013: "Device announce", 
    0x8004: "Simple Descriptor Response", 0x8005: "Active Endpoints Response", 0x8006: "Match Descriptor Response",
    0x801D: "Extended Simple Descriptor Response", 0x801E: "Extended Active Endpoint Response",
    0x8021: "Bind Response", 0x8022: "Unbind Response", 0x8023: "Bind Register Response"
]

@Field static final Map<Integer, String> ZigbeeGeneralCommandEnum = [
    0x00: "Read Attributes", 0x01: "Read Attributes Response", 0x02: "Write Attributes",
    0x03: "Write Attributes Undivided", 0x04: "Write Attributes Response", 0x05: "Write Attributes No Response",
    0x06: "Configure Reporting", 0x07: "Configure Reporting Response", 0x08: "Read Reporting Configuration",
    0x09: "Read Reporting Configuration Response", 0x0A: "Report Attributes", 0x0B: "Default Response",
    0x0C: "Discover Attributes", 0x0D: "Discover Attributes Response", 0x0E: "Read Attributes Structured",
    0x0F: "Write Attributes Structured", 0x10: "Write Attributes Structured Response",
    0x11: "Discover Commands Received", 0x12: "Discover Commands Received Response",
    0x13: "Discover Commands Generated", 0x14: "Discover Commands Generated Response",
    0x15: "Discover Attributes Extended", 0x16: "Discover Attributes Extended Response"
]