package com.ecosense.app.e2e.phaseb1

import android.content.Context
import android.content.pm.PackageManager
import androidx.test.core.app.ApplicationProvider
import com.ecosense.app.BuildConfig
import com.ecosense.app.core.data.seed.KnowledgeSeedDto
import com.ecosense.app.core.data.seed.StandardSeedDto
import com.ecosense.app.core.model.PollutionType
import java.io.File
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Phase B-1 E2E Suite for F18 — Engineering Docs, Assets, Manifest & FileProvider:
 * Covers T1-F18-01, T1-F18-05, T2-F18-04, and T2-F18-05.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PhaseB1BuildManifestAssetsE2eTest {

    private val json = Json { ignoreUnknownKeys = false }

    private fun resolveProjectRoot(): File {
        val start = File(System.getProperty("user.dir") ?: ".")
        return generateSequence(start.absoluteFile) { it.parentFile }
            .firstOrNull { File(it, "settings.gradle.kts").exists() }
            ?: error("Unable to locate project root (settings.gradle.kts) from ${start.absolutePath}")
    }

    @Test
    fun t1_f18_01_engineeringDocumentationFilesExistAndAreNonEmpty() {
        val root = resolveProjectRoot()
        val readme = File(root, "README.md")
        val plan = File(root, "PLAN.md")
        val progress = File(root, "PROGRESS.md")

        for (doc in listOf(readme, plan, progress)) {
            assertTrue("Missing engineering doc: ${doc.absolutePath}", doc.exists())
            val content = doc.readText(Charsets.UTF_8)
            assertTrue("Engineering doc ${doc.name} is blank", content.isNotBlank())
            assertTrue(
                "Engineering doc ${doc.name} should mention EcoSense",
                content.contains("EcoSense", ignoreCase = true)
            )
        }
    }

    @Test
    fun t1_f18_05_and_t2_f18_04_assetsAndSdkMetadataConformToSchemasAndStandards() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val appInfo = context.applicationInfo
        assertEquals(BuildConfig.APPLICATION_ID, context.packageName)
        assertTrue(BuildConfig.APPLICATION_ID in setOf("com.ecosense.app", "com.ecosense.app.preview", "com.ecosense.app.preview.campus"))
        assertTrue("Model weights must be downloaded, not bundled",
            context.assets.list("models").orEmpty().none { it.endsWith(".gguf", ignoreCase = true) })
        assertTrue("Expected minSdk >= 26, got ${appInfo.minSdkVersion}", appInfo.minSdkVersion >= 26)
        assertEquals(35, appInfo.targetSdkVersion)

        // Read bundled assets via Android AssetManager and project source tree
        val standardsRaw = context.assets.open("standards.json").bufferedReader(Charsets.UTF_8).use {
            it.readText()
        }
        val standardsDtos = json.decodeFromString<List<StandardSeedDto>>(standardsRaw)
        assertEquals(94, standardsDtos.size)
        val standardEntities = standardsDtos.map { it.toEntity() }
        assertEquals(
            setOf(
                "GB 3096—2008",
                "GB 10070—88",
                "GB 8702—2014",
                "GB/T 35626—2017",
                "GB/T 18883—2022",
                "GBZ 2.2—2007"
            ),
            standardEntities.map { it.standardCode }.toSet()
        )

        val kbRaw = context.assets.open("knowledge_base.json").bufferedReader(Charsets.UTF_8).use {
            it.readText()
        }
        val kbDtos = json.decodeFromString<List<KnowledgeSeedDto>>(kbRaw)
        assertEquals(5, kbDtos.size)
        val kbEntities = kbDtos.map { it.toEntity() }
        assertEquals(PollutionType.entries.toSet(), kbEntities.map { it.pollutionType }.toSet())

        for (entry in kbEntities) {
            assertTrue("${entry.id} missing 1. 污染源控制", entry.sourceControl.contains("1. 污染源控制"))
            assertTrue("${entry.id} missing 2. 传播途径控制", entry.pathControl.contains("2. 传播途径控制"))
            assertTrue("${entry.id} missing 3. 接收端防护", entry.receiverProtection.contains("3. 接收端防护"))
            assertTrue("${entry.id} missing 4. 治理措施适用条件", entry.applicableConditions.contains("4. 治理措施适用条件"))
            assertTrue("${entry.id} missing 5. 治理效果评价方法", entry.evaluationMethod.contains("5. 治理效果评价方法"))
            assertTrue("${entry.id} missing standardRefs", entry.standardRefs.isNotBlank())
        }
    }

    @Suppress("DEPRECATION")
    @Test
    fun t2_f18_05_fileProviderAuthorityAndFilePathsXmlCoverExportDirectories() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val expectedAuthority = "${context.packageName}.fileprovider"

        val pkgInfo = context.packageManager.getPackageInfo(
            context.packageName,
            PackageManager.GET_PROVIDERS or PackageManager.GET_META_DATA
        )
        val provider = pkgInfo.providers?.firstOrNull { it.authority == expectedAuthority }
        assertNotNull("Expected FileProvider with authority $expectedAuthority", provider)
        assertEquals("androidx.core.content.FileProvider", provider!!.name)
        assertFalse("FileProvider must not be exported", provider.exported)
        assertTrue("FileProvider must grant URI permissions", provider.grantUriPermissions)

        // Verify file_paths.xml source declares exports/ and reports/
        val root = resolveProjectRoot()
        val filePathsXml = File(root, "app/src/main/res/xml/file_paths.xml")
        assertTrue(filePathsXml.exists())
        val xmlContent = filePathsXml.readText(Charsets.UTF_8)
        assertTrue(xmlContent.contains("exports/"))
        assertTrue(xmlContent.contains("reports/"))

        val resourceId = provider.metaData.getInt("android.support.FILE_PROVIDER_PATHS")
        val declaredRoots = mutableMapOf<String, Pair<String, String>>()
        context.resources.getXml(resourceId).use { parser ->
            while (parser.next() != org.xmlpull.v1.XmlPullParser.END_DOCUMENT) {
                if (parser.eventType == org.xmlpull.v1.XmlPullParser.START_TAG && parser.depth == 2) {
                    declaredRoots[parser.getAttributeValue(null, "name")] = parser.name to parser.getAttributeValue(null, "path")
                }
            }
        }
        assertEquals(mapOf(
            "shared_exports" to ("cache-path" to "exports/"),
            "app_updates" to ("cache-path" to "app-updates/"),
            "saved_reports" to ("files-path" to "reports/")
        ), declaredRoots)
        // Canonical paths and URI reads use Android's filesystem in ExportSharingAndroidTest.
    }
}
