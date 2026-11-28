package com.kutv.music

import androidx.test.platform.app.InstrumentationRegistry
import com.kutv.music.core.model.LibrarySection
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/** Opt-in production endpoints; no response injection and no credential export. */
class TvContentExpansionLiveTest {
    @Test fun signedInAccountLibraryIsReadableWithoutMovingCredentials() = runBlocking {
        assumeTrue(InstrumentationRegistry.getArguments().getString("kutvLiveLibrary") == "true")
        AppGraph.initialize(InstrumentationRegistry.getInstrumentation().targetContext)
        assumeTrue("This isolated debug install needs its own real QR login", AppGraph.credentialStore.loadCredentials() != null)
        for (section in listOf(LibrarySection.CREATED_PLAYLISTS, LibrarySection.FAVORITE_PLAYLISTS, LibrarySection.FAVORITE_SONGS)) {
            val result = AppGraph.tvContentRepository.librarySection(section, null)
            assertTrue("Account section ${section.name} failed: ${result.exceptionOrNull()?.javaClass?.simpleName}", result.isSuccess)
            val page = result.getOrThrow()
            android.util.Log.i("KUTV_LIBRARY_LIVE", "${section.name}: mapped=${page.items.size}, hasMore=${page.nextCursor != null}")
        }
    }

}
