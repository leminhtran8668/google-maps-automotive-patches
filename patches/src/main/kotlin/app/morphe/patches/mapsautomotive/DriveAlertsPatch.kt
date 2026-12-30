package app.morphe.patches.mapsautomotive

import app.morphe.patcher.extensions.InstructionExtensions.addInstruction
import app.morphe.patcher.patch.bytecodePatch

private const val DRIVE_ALERTS_CLASS = "Lapp/morphe/extension/mapsautomotive/patches/DriveAlerts;"

@Suppress("unused")
val driveAlertsPatch = bytecodePatch(
    name = "Drive alerts (Vietnam)",
    description = "Rest reminder, nearby charging stations and camera warnings on the Maps screen.",
    default = true,
) {
    compatibleWith(compatibility)
    dependsOn(automotiveMicroGPatch)

    execute {
        requireExtensionMethod(DRIVE_ALERTS_CLASS, "install", listOf("Landroid/app/Activity;"), "V")
        val method = findHierarchyHook(MAIN_CLASS, "Maps activity onCreate") {
            it.name == "onCreate" && it.returnType == "V" &&
                it.parameterTypes.map { type -> type.toString() } == listOf("Landroid/os/Bundle;")
        }
        method.addInstruction(0, "invoke-static/range { p0 .. p0 }, $DRIVE_ALERTS_CLASS->install(Landroid/app/Activity;)V")
    }
}
