package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.core.Cloud189TvClient
import com.example.core.LocalStorageRepository
import com.example.core.StorageAccount
import com.example.core.StorageProtocol
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExampleRobolectricTest {

  @Test
  fun `read string from context`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val appName = context.getString(R.string.app_name)
    assertTrue("Expected non-blank app_name", appName.isNotBlank())
  }

  @Test
  fun `cloud189 json session parsing and unconditional backup export work`() {
    val jsonSession = Cloud189TvClient.parseSessionPayload(
      """{"sessionKey":"skA","sessionSecret":"ssA","familySessionKey":"fsk","familySessionSecret":"fss","accessToken":"at","refreshToken":"rt","loginName":"138****0000"}"""
    )
    assertEquals("skA", jsonSession?.sessionKey)
    assertEquals("ssA", jsonSession?.sessionSecret)
    assertEquals("fsk", jsonSession?.familySessionKey)
    assertEquals("fss", jsonSession?.familySessionSecret)
    assertEquals("at", jsonSession?.accessToken)
    assertEquals("rt", jsonSession?.refreshToken)

    val context = ApplicationProvider.getApplicationContext<Context>()
    val repo = LocalStorageRepository(context)
    val acc = StorageAccount(
      id = "c189_backup_test",
      name = "天翼测试",
      serverUrl = Cloud189TvClient.API_BASE,
      protocol = StorageProtocol.CLOUD_189_TV,
      deviceId = "138****0000",
      refreshToken = "rt_keep",
      queryToken = "at_keep",
      cloud189SessionKey = "sk_keep",
      cloud189SessionSecret = "ss_keep",
      cloud189FamilySessionKey = "fsk_keep",
      cloud189FamilySessionSecret = "fss_keep",
    )
    repo.saveStorageAccount(acc, addToHome = true)

    val exported = repo.exportBackupJson(includeCredentials = false)
    assertTrue(exported.contains("sk_keep"))
    assertTrue(exported.contains("ss_keep"))
    assertTrue(exported.contains("fsk_keep"))
    assertTrue(exported.contains("at_keep"))
    assertTrue(exported.contains("rt_keep"))

    repo.deleteStorageAccount(acc.id)
    assertEquals(null, repo.getStorageAccount(acc.id))

    val importRes = repo.importBackupJson(exported)
    assertTrue(importRes.isSuccess)
    val restored = repo.getStorageAccount(acc.id)
    assertEquals("sk_keep", restored?.cloud189SessionKey)
    assertEquals("ss_keep", restored?.cloud189SessionSecret)
    assertEquals("fsk_keep", restored?.cloud189FamilySessionKey)
    assertEquals("fss_keep", restored?.cloud189FamilySessionSecret)
    assertEquals("at_keep", restored?.queryToken)
    assertEquals("rt_keep", restored?.refreshToken)
  }
}
