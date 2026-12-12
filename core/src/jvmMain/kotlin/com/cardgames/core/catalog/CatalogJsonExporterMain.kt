package com.cardgames.core.catalog

import com.cardgames.core.families.DefaultFamilyRegistry

/**
 * CLI entrypoint used to regenerate `core/src/commonMain/resources/catalog/i18n/en.json`
 * directly from [DefaultFamilyRegistry] so JSON catalog assets stay in lockstep with Kotlin presets.
 */
object CatalogJsonExporterMain {
    @JvmStatic
    fun main(args: Array<String>) {
        val outPath = args.firstOrNull() ?: "core/src/commonMain/resources/catalog/i18n/en.json"
        val bundle = CatalogLocalizationRegistry.buildEnglishBundle(DefaultFamilyRegistry.create())
        val json = CatalogLocalizationRegistry.exportBundleToJson(bundle)
        val file = java.io.File(outPath)
        file.parentFile?.mkdirs()
        file.writeText(json, Charsets.UTF_8)
        println("Exported ${bundle.presetCount} curated presets to ${file.path} (${json.length} bytes)")
    }
}
