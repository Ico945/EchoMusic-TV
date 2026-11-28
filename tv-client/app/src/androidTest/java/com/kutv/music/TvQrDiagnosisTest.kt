package com.kutv.music

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.kutv.music.application.auth.AndroidQrImageRenderer
import com.kutv.music.application.auth.AuthUseCases
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class TvQrDiagnosisTest {
    @Test
    fun beginQrWithFakeRendererReportsTheRealFailure() = runBlocking {
        run {
            AppGraph.initialize(androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().targetContext)
            val result = runCatching {
                AuthUseCases(AppGraph.sessionManager, { "data:image/png;base64,AAAA" }).beginQr()
            }
            result.fold(
                onSuccess = {
                    assertTrue(it.qrImageDataUrl!!.startsWith("data:image/png;base64"))
                },
                onFailure = { error ->
                    fail("beginQr failed: ${error.javaClass.name}: ${error.message} cause=${error.cause?.javaClass?.name}: ${error.cause?.message}")
                },
            )
        }
    }

    @Test
    fun realQrRendererProducesAPngDataUrlForTheOfficialQr() {
        val rendered = AndroidQrImageRenderer.render("https://h5.kugou.com/apps/loginQRCode/html/index.html?appid=3116&key=TESTKEY123")
        assertTrue(rendered.startsWith("data:image/png;base64,"))
        assertTrue(rendered.length > 100)
    }

    @Test
    fun fullAuthFlowWithRealRendererSucceedsOrReportsTheExactFailure() = runBlocking {
        run {
            AppGraph.initialize(androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().targetContext)
            val result = runCatching {
                AuthUseCases(AppGraph.sessionManager, AndroidQrImageRenderer::render).beginQr()
            }
            result.fold(
                onSuccess = {
                    assertTrue(it.qrImageDataUrl!!.startsWith("data:image/png;base64,"))
                    assertTrue(it.state == "qrPending")
                },
                onFailure = { error ->
                    fail("full beginQr failed: ${error.javaClass.name}: ${error.message} cause=${error.cause?.javaClass?.name}: ${error.cause?.message}")
                },
            )
        }
    }

}
