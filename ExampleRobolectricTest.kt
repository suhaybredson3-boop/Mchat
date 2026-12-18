package com.example

import android.content.Context
import androidx.credentials.CredentialManager
import androidx.test.core.app.ApplicationProvider
import com.example.auth.findActivity
import com.example.auth.findComponentActivity
import com.example.auth.onGoogleSignInClicked
import com.example.data.preferences.AppLanguage
import kotlinx.coroutines.test.TestScope
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExampleRobolectricTest {

  @Test
  fun `read string from context and oauth client id`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val appName = context.getString(R.string.app_name)
    assertTrue("Expected non-blank app_name", appName.isNotBlank())
    val webClientId = context.getString(R.string.default_web_client_id)
    assertTrue("Expected OAuth default_web_client_id", webClientId.isNotBlank())
  }

  @Test
  fun `localized context preserves foreground ComponentActivity for Google Sign-In`() {
    val controller = Robolectric.buildActivity(MainActivity::class.java).create().start().resume()
    val activity = controller.get()

    AppLanguage.entries.forEach { language ->
      val (wrappedContext, _) = createLocalizedContext(
        baseContext = activity,
        baseConfig = activity.resources.configuration,
        language = language
      )
      assertSame(
        "Localized context for ${language.code} must preserve MainActivity",
        activity,
        wrappedContext.findActivity()
      )
      assertSame(
        "Localized context for ${language.code} must resolve ComponentActivity",
        activity,
        wrappedContext.findComponentActivity()
      )
      assertTrue(wrappedContext.getString(R.string.sign_in_with_google).isNotBlank())
    }

    controller.pause().stop().destroy()
  }

  @Test
  fun `applicationContext never resolves as Activity and null activity fails gracefully`() {
    val appContext = ApplicationProvider.getApplicationContext<Context>()
    assertNull(appContext.findActivity())
    assertNull(appContext.findComponentActivity())

    var capturedError: String? = null
    onGoogleSignInClicked(
      activity = appContext.findComponentActivity(),
      credentialManager = CredentialManager.create(appContext),
      onAuthSuccess = {},
      onAuthError = { capturedError = it },
      scope = TestScope()
    )
    assertNotNull(capturedError)
    assertEquals(
      "Unable to launch Google Sign-In without an active Activity context",
      capturedError
    )
  }
}
