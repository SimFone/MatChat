package org.matchat.client.arch

import com.lemonappdev.konsist.api.Konsist
import com.lemonappdev.konsist.api.verify.assertTrue
import org.junit.Test

/** Konsist's `file.path` uses the host OS separator; normalise to '/' so the
 *  `/feature/` filter matches on Windows too (otherwise it selected nothing
 *  there and the rule silently enforced against an empty set). */
private fun String.unix() = replace('\\', '/')

/**
 * Every screen extends SoftkeyFragment and declares its softkey labels
 * (AGENTS.md §4). A label may be empty, but the declaration is required — this is
 * the "fails a unit test" gate the spec refers to. Also verifies no feature module
 * adds touch listeners (NoTouchListeners, PLAN.md §8.4).
 */
class SoftkeyContractTest {

    @Test
    fun `every SoftkeyFragment subclass declares leftLabel and centerLabel`() {
        Konsist.scopeFromProject()
            .classes()
            .filter { klass -> klass.parents().any { it.name == "SoftkeyFragment" } }
            .assertTrue { klass ->
                val names = klass.properties().map { it.name }
                "leftLabel" in names && "centerLabel" in names
            }
    }

    @Test
    fun `no feature screen sets an OnClickListener on a non-focusable touch target`() {
        // No touch listeners or swipe/gesture APIs in feature modules (AGENTS.md §0
        // rule 2, §4). CENTER activation uses performClick on focusable rows, which
        // is allowed. Named exception: the image viewer's ZoomPanImageView adds
        // pinch/drag on top of its keypad zoom/pan, which stays the full set
        // (docs/adr/0011) — a touchscreen extra, never the only way.
        Konsist.scopeFromProject()
            .files
            .filter { it.path.unix().contains("/feature/") }
            .filterNot { it.path.unix().endsWith("/feature/timeline/ZoomPanImageView.kt") }
            .assertTrue { file ->
                !file.text.contains("setOnTouchListener") &&
                    !file.text.contains("GestureDetector")
            }
    }
}
