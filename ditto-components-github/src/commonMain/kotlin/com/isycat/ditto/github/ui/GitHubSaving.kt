package com.isycat.ditto.github.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import com.isycat.compose.ditto.DittoSized
import com.isycat.compose.ditto.DittoSizes
import com.isycat.compose.ditto.Option
import com.isycat.compose.ditto.PropertyRow
import com.isycat.compose.ditto.SelectField
import kotlinx.coroutines.CompletableDeferred
import toolkit.text.loc

/** Where a document is saved from a page, which has no file dialog of its own. */
internal enum class SaveAnswer { FILE, GITHUB }

/** Test tag of the menu that says what a document is saved as. */
const val SAVE_TYPE = "save-type"

/** The question, answered with null where it is cancelled; one file is called [oneFile]. */
internal class SaveQuestion(val oneFile: String) {
    val answer = CompletableDeferred<SaveAnswer?>()
}

/** What a page that keeps no places saves as files, and what goes into a repository instead. */
class SavedInPage(private val git: GitController) {
    /** The documents saved as a file here, which are saved as one again without a question. */
    private val downloaded = mutableSetOf<GitDocument>()

    /**
     * Whether [document] is saved as a file, which the menu calls [oneFile] ("Design (.design)"), asked the first time and
     * where [ask]ed; not where it goes into a repository on GitHub or the person cancels.
     */
    suspend fun asFile(document: GitDocument, ask: Boolean, oneFile: String): Boolean {
        val answer = if (git.gitHubOffered && (ask || document !in downloaded)) asked(oneFile) else SaveAnswer.FILE
        if (answer == SaveAnswer.GITHUB) git.connect(document)
        if (answer != SaveAnswer.FILE) return false
        downloaded.retainAll(git.program.documents.toSet())
        downloaded += document
        return true
    }

    private suspend fun asked(oneFile: String): SaveAnswer? {
        val question = SaveQuestion(oneFile)
        git.saveQuestion = question
        return try {
            question.answer.await()
        } finally {
            git.saveQuestion = null
        }
    }
}

/** The types a page saves as, one file at first. A project on GitHub is gone on with as it is chosen, as no file is saved then. */
@Composable
internal fun SaveQuestionDialog(question: SaveQuestion) = AnswerDialog(
    "Save as".loc,
    { question.answer.complete(null) },
    "Save".loc,
    { question.answer.complete(SaveAnswer.FILE) },
) {
    PropertyRow("Type".loc) {
        // As high as the dialog's buttons, inside the row, which would make it one of a panel's.
        DittoSized(DittoSizes.Standard) {
            SelectField(
                listOf(Option(SaveAnswer.FILE, question.oneFile), Option(SaveAnswer.GITHUB, "Project on GitHub…".loc)),
                SaveAnswer.FILE,
                { if (it == SaveAnswer.GITHUB) question.answer.complete(it) },
                "Type".loc,
                Modifier.weight(1f).testTag(SAVE_TYPE),
            )
        }
    }
}
