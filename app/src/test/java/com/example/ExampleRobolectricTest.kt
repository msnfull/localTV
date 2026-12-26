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

  @Test
  fun `cloud logins export excludes non-qr accounts and import appends without overwriting`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val repo = LocalStorageRepository(context)

    val existingQuark = StorageAccount(
      id = "q_existing",
      name = "我的夸克-本地",
      serverUrl = "https://open-api-drive.quark.cn",
      protocol = StorageProtocol.QUARK_TV,
      refreshToken = "rt_quark_existing",
    )
    val webdav = StorageAccount(
      id = "dav_1",
      name = "家里NAS",
      serverUrl = "http://192.168.1.10:5244/dav",
      protocol = StorageProtocol.WEBDAV,
      username = "admin",
      password = "secret_password",
    )
    val newCloud189 = StorageAccount(
      id = "c189_new",
      name = "天翼换机测试",
      serverUrl = Cloud189TvClient.API_BASE,
      protocol = StorageProtocol.CLOUD_189_TV,
      deviceId = "13900001111@189.cn",
      cloud189SessionKey = "sk_new",
      cloud189SessionSecret = "ss_new",
      queryToken = "at_new",
    )
    repo.saveStorageAccount(existingQuark, addToHome = true)
    repo.saveStorageAccount(webdav, addToHome = true)
    repo.saveStorageAccount(newCloud189, addToHome = true)

    val exported = repo.exportCloudLoginsJson()
    assertTrue(exported.contains("q_existing"))
    assertTrue(exported.contains("c189_new"))
    assertTrue(!exported.contains("dav_1"))
    assertTrue(!exported.contains("secret_password"))

    // 模拟目标设备：保留 existingQuark（改动本地名称验证不会被覆盖）与 webdav，删除 newCloud189
    repo.deleteStorageAccount(newCloud189.id)
    repo.saveStorageAccount(existingQuark.copy(name = "本地已修改名称"), addToHome = true)

    val preview = repo.previewCloudLoginsImport(exported).getOrThrow()
    assertEquals(1, preview.newAccounts.size)
    assertEquals("c189_new", preview.newAccounts.first().id)
    assertEquals(1, preview.conflicts.size)
    assertEquals("q_existing", preview.conflicts.first().existing.id)

    val importRes = repo.importCloudLoginsJson(exported, overwriteExisting = false).getOrThrow()
    assertEquals(1, importRes.accountsAdded)
    assertEquals(0, importRes.accountsOverwritten)
    assertEquals(1, importRes.accountsSkipped)

    // 现有夸克未被覆盖，WebDAV 未被删除，新天翼已追加
    assertEquals("本地已修改名称", repo.getStorageAccount("q_existing")?.name)
    assertEquals("家里NAS", repo.getStorageAccount("dav_1")?.name)
    assertEquals("sk_new", repo.getStorageAccount("c189_new")?.cloud189SessionKey)

    // 即使用普通「导入设置」入口导入 cloud_logins 文件，也不会覆盖现有账号
    val renamedAgain = existingQuark.copy(name = "仍保持本地名称")
    repo.saveStorageAccount(renamedAgain, addToHome = true)
    val backupRes = repo.importBackupJson(exported).getOrThrow()
    assertEquals(0, backupRes.accountsImported)
    assertEquals("仍保持本地名称", repo.getStorageAccount("q_existing")?.name)

    // 确认覆盖模式：更新冲突账号凭据与名称，保留现有 ID 与其余网盘
    val updatedQuark = existingQuark.copy(
      id = "q_other_id_same_token",
      name = "导入的新夸克名称",
      refreshToken = "rt_quark_existing",
      queryToken = "qt_updated",
    )
    repo.saveStorageAccount(updatedQuark, addToHome = false)
    val reExported = repo.exportCloudLoginsJson()
    repo.deleteStorageAccount(updatedQuark.id)

    val overwriteRes = repo.importCloudLoginsJson(reExported, overwriteExisting = true).getOrThrow()
    assertEquals(0, overwriteRes.accountsAdded)
    assertTrue(overwriteRes.accountsOverwritten >= 1)
    assertEquals("家里NAS", repo.getStorageAccount("dav_1")?.name)
    assertEquals("sk_new", repo.getStorageAccount("c189_new")?.cloud189SessionKey)
  }
}
