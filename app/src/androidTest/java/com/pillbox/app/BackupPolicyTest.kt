package com.pillbox.app

import android.content.Context
import android.content.pm.ApplicationInfo
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.xmlpull.v1.XmlPullParser

/**
 * 系统备份策略：健康记录不进入云备份，也不随设备迁移复制。
 */
@RunWith(AndroidJUnit4::class)
class BackupPolicyTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test
    fun backupIsDisabledForSensitiveRecords() {
        val info = context.applicationInfo
        assertEquals(
            "应用不应允许系统备份",
            0,
            info.flags and ApplicationInfo.FLAG_ALLOW_BACKUP,
        )
    }

    @Test
    fun dataExtractionRulesExcludeEveryDomain() {
        val sections = mutableMapOf<String, MutableSet<String>>()
        var currentSection: String? = null

        val parser = context.resources.getXml(R.xml.data_extraction_rules)
        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            if (event == XmlPullParser.START_TAG) {
                when (parser.name) {
                    "cloud-backup", "device-transfer" -> {
                        currentSection = parser.name
                        sections[currentSection] = mutableSetOf()
                    }

                    "exclude" -> {
                        val domain = parser.getAttributeValue(null, "domain")
                        val section = currentSection
                        if (domain != null && section != null) {
                            sections.getValue(section).add(domain)
                        }
                    }
                }
            } else if (event == XmlPullParser.END_TAG &&
                (parser.name == "cloud-backup" || parser.name == "device-transfer")
            ) {
                currentSection = null
            }
            event = parser.next()
        }

        val expected = setOf(
            "root",
            "file",
            "database",
            "sharedpref",
            "external",
            "device_root",
            "device_file",
            "device_database",
            "device_sharedpref",
        )
        assertEquals("云备份应排除全部目录", expected, sections["cloud-backup"])
        assertEquals("设备迁移应排除全部目录", expected, sections["device-transfer"])
    }
}
