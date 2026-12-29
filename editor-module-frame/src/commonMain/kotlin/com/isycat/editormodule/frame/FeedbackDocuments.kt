package com.isycat.editormodule.frame

import com.isycat.editormodule.host.HostDocuments
import toolkit.bugs.FeedbackDocument

/**
 * The document in front, for the feedback card to offer ([toolkit.bugs.BugSource.document]): with its unsaved work, as it
 * is when the feedback is sent. Null where none shows, or none that can be sent. The frame's own reports have it; a
 * program that sets its [toolkit.bugs.BugFiling.source] itself passes it on.
 */
fun HostDocuments.feedbackDocument(): FeedbackDocument? =
    front?.takeIf(::hasContent)?.let { document -> FeedbackDocument { contentOf(document) } }
