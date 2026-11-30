package com.spreedly.example.samplebackend

import android.content.Context
import androidx.annotation.XmlRes
import androidx.test.core.app.ApplicationProvider
import com.spreedly.app.R
import com.spreedly.example.repository.PaymentMethodRepository
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.xmlpull.v1.XmlPullParser

@RunWith(RobolectricTestRunner::class)
class SampleBackendBackupRulesTest {
  // getSharedPreferences(name, ...) writes the file as "$name.xml" under shared_prefs/.
  // AOSP's FullBackup.parseRules() auto-appends ".xml" to a sharedpref-domain exclude path
  // that doesn't already end in it, so a bare-name path (no ".xml") was never actually
  // broken -- the explicit ".xml" here just matches the real filename directly, the same
  // way the official Android examples write it, rather than relying on that parser special
  // case.
  private val required =
      listOf("${SampleAppOwnerSecret.PREFS_NAME}.xml", "${PaymentMethodRepository.PREFS_NAME}.xml")

  @Test
  fun `cloud backup rules exclude owner and saved-card prefs`() {
    val context: Context = ApplicationProvider.getApplicationContext()
    val excluded =
        excludedSharedPrefPaths(
            context,
            R.xml.data_extraction_rules,
            parentSection = "cloud-backup",
        )
    assertTrue(excluded.containsAll(required))
  }

  @Test
  fun `device transfer rules exclude owner and saved-card prefs`() {
    val context: Context = ApplicationProvider.getApplicationContext()
    val excluded =
        excludedSharedPrefPaths(
            context,
            R.xml.data_extraction_rules,
            parentSection = "device-transfer",
        )
    assertTrue(excluded.containsAll(required))
  }

  @Test
  fun `legacy full backup rules exclude owner and saved-card prefs`() {
    val context: Context = ApplicationProvider.getApplicationContext()
    val excluded = excludedSharedPrefPaths(context, R.xml.backup_rules)
    assertTrue(excluded.containsAll(required))
  }

  private fun excludedSharedPrefPaths(
      context: Context,
      @XmlRes resId: Int,
      parentSection: String? = null,
  ): Set<String> {
    val parser = context.resources.getXml(resId)
    val excludedPaths = mutableSetOf<String>()
    val sectionStack = ArrayDeque<String>()
    var event = parser.eventType
    while (event != XmlPullParser.END_DOCUMENT) {
      when (event) {
        XmlPullParser.START_TAG -> {
          val name = parser.name
          sectionStack.addLast(name)
          if (name == "exclude" &&
              parser.getAttributeValue(null, "domain") == "sharedpref" &&
              isInsideSection(sectionStack, parentSection)
          ) {
            excludedPaths += parser.getAttributeValue(null, "path")
          }
        }
        XmlPullParser.END_TAG -> {
          if (sectionStack.isNotEmpty()) {
            sectionStack.removeLast()
          }
        }
      }
      event = parser.next()
    }
    return excludedPaths
  }

  private fun isInsideSection(stack: ArrayDeque<String>, parentSection: String?): Boolean {
    if (parentSection == null) {
      return true
    }
    return parentSection in stack
  }
}