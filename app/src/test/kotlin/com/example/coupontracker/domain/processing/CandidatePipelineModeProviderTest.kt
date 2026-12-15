package com.example.coupontracker.domain.processing

import android.content.SharedPreferences
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.junit.Assert.assertEquals
import org.junit.Test

class CandidatePipelineModeProviderTest {
    @Test
    fun `new install defaults to review only and records current semantics`() {
        val fixture = fixture(stored = null, semanticsVersion = 0)

        assertEquals(CandidatePipelineMode.AUTHORITATIVE_REVIEW_ONLY, fixture.provider.current())
        verify {
            fixture.editor.putString(
                CandidatePipelineModeProvider.KEY,
                CandidatePipelineMode.AUTHORITATIVE_REVIEW_ONLY.name
            )
            fixture.editor.putInt(
                CandidatePipelineModeProvider.SEMANTICS_VERSION_KEY,
                CandidatePipelineModeProvider.CURRENT_SEMANTICS_VERSION
            )
        }
    }

    @Test
    fun `old shadow semantics migrate once to review only`() {
        val fixture = fixture(CandidatePipelineMode.SHADOW.name, semanticsVersion = 0)

        assertEquals(
            CandidatePipelineMode.AUTHORITATIVE_REVIEW_ONLY,
            fixture.provider.current()
        )
        verify {
            fixture.editor.putString(
                CandidatePipelineModeProvider.KEY,
                CandidatePipelineMode.AUTHORITATIVE_REVIEW_ONLY.name
            )
            fixture.editor.putInt(
                CandidatePipelineModeProvider.SEMANTICS_VERSION_KEY,
                CandidatePipelineModeProvider.CURRENT_SEMANTICS_VERSION
            )
        }
    }

    @Test
    fun `shadow migration is idempotent after semantics version is recorded`() {
        var stored: String? = CandidatePipelineMode.SHADOW.name
        var version = 0
        val preferences = mockk<SharedPreferences>()
        val editor = mockk<SharedPreferences.Editor>(relaxed = true)
        every { preferences.getString(CandidatePipelineModeProvider.KEY, any()) } answers { stored }
        every {
            preferences.getInt(CandidatePipelineModeProvider.SEMANTICS_VERSION_KEY, any())
        } answers { version }
        every { preferences.edit() } returns editor
        every { editor.putString(CandidatePipelineModeProvider.KEY, any()) } answers {
            stored = args[1] as String
            editor
        }
        every {
            editor.putInt(CandidatePipelineModeProvider.SEMANTICS_VERSION_KEY, any())
        } answers {
            version = args[1] as Int
            editor
        }
        val provider = CandidatePipelineModeProvider(preferences)

        assertEquals(CandidatePipelineMode.AUTHORITATIVE_REVIEW_ONLY, provider.current())
        assertEquals(CandidatePipelineMode.AUTHORITATIVE_REVIEW_ONLY, provider.current())

        verify(exactly = 1) { editor.putString(CandidatePipelineModeProvider.KEY, any()) }
        verify(exactly = 1) {
            editor.putInt(CandidatePipelineModeProvider.SEMANTICS_VERSION_KEY, any())
        }
    }

    @Test
    fun `old explicit off remains off during semantics migration`() {
        val fixture = fixture(CandidatePipelineMode.OFF.name, semanticsVersion = 0)

        assertEquals(CandidatePipelineMode.OFF, fixture.provider.current())
        verify {
            fixture.editor.putString(
                CandidatePipelineModeProvider.KEY,
                CandidatePipelineMode.OFF.name
            )
            fixture.editor.putInt(
                CandidatePipelineModeProvider.SEMANTICS_VERSION_KEY,
                CandidatePipelineModeProvider.CURRENT_SEMANTICS_VERSION
            )
        }
    }

    @Test
    fun `current semantics preserve explicit shadow`() {
        val fixture = fixture(
            CandidatePipelineMode.SHADOW.name,
            CandidatePipelineModeProvider.CURRENT_SEMANTICS_VERSION
        )

        assertEquals(CandidatePipelineMode.SHADOW, fixture.provider.current())
        verify(exactly = 0) { fixture.preferences.edit() }
    }

    @Test
    fun `provider persists mode together with current semantics`() {
        val fixture = fixture(stored = null, semanticsVersion = 0)

        fixture.provider.set(CandidatePipelineMode.SHADOW)

        verify {
            fixture.editor.putString(
                CandidatePipelineModeProvider.KEY,
                CandidatePipelineMode.SHADOW.name
            )
            fixture.editor.putInt(
                CandidatePipelineModeProvider.SEMANTICS_VERSION_KEY,
                CandidatePipelineModeProvider.CURRENT_SEMANTICS_VERSION
            )
        }
    }

    @Test
    fun `closed installed gate makes configured authoritative mode effectively review only`() {
        val modeProvider = fixture(
            CandidatePipelineMode.AUTHORITATIVE_SINGLE.name,
            CandidatePipelineModeProvider.CURRENT_SEMANTICS_VERSION
        ).provider

        assertEquals(CandidatePipelineMode.AUTHORITATIVE_REVIEW_ONLY, modeProvider.effectiveCurrent())
    }

    private fun fixture(stored: String?, semanticsVersion: Int): Fixture {
        val preferences = mockk<SharedPreferences>()
        val editor = mockk<SharedPreferences.Editor>(relaxed = true)
        every { preferences.getString(CandidatePipelineModeProvider.KEY, any()) } returns stored
        every {
            preferences.getInt(CandidatePipelineModeProvider.SEMANTICS_VERSION_KEY, any())
        } returns semanticsVersion
        every { preferences.edit() } returns editor
        every { editor.putString(any(), any()) } returns editor
        every { editor.putInt(any(), any()) } returns editor
        return Fixture(preferences, editor, CandidatePipelineModeProvider(preferences))
    }

    private data class Fixture(
        val preferences: SharedPreferences,
        val editor: SharedPreferences.Editor,
        val provider: CandidatePipelineModeProvider
    )
}
