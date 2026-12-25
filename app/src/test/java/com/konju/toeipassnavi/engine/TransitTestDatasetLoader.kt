package com.konju.toeipassnavi.engine

import org.junit.Assert.assertNotNull
import java.io.File

internal object TransitTestDatasetLoader {
    fun loadAssetsDataset(): TransitDataset {
        val assetFile = listOf(
            File("src/main/assets/transit-data.json"),
            File("app/src/main/assets/transit-data.json")
        ).firstOrNull { it.exists() }
        assertNotNull("transit-data.json should exist in assets", assetFile)
        return TransitDataParser.parse(assetFile!!.readText(Charsets.UTF_8))
    }
}
