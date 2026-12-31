package toolkit.ui

import com.isycat.compose.ditto.DittoWords
import toolkit.text.inSentence
import toolkit.text.loc

/** What the ditto design's parts say by themselves, in the language shown. */
internal object DittoWordsInLanguage : DittoWords() {
    override val add: String get() = "Add".loc
    override val addTag: String get() = "Add a tag".loc
    override val apply: String get() = "Apply".loc
    override val back: String get() = "Back".loc
    override val browse: String get() = "Choose…".loc
    override val cancel: String get() = "Cancel".loc
    override val clear: String get() = "Clear".loc
    override val close: String get() = "Close".loc
    override val done: String get() = "Done".loc
    override val fold: String get() = "Fold".loc
    override val open: String get() = "Open".loc(context = "unfolds a panel")
    override val dockLeft: String get() = "Dock left".loc
    override val dockRight: String get() = "Dock right".loc
    override val float: String get() = "Float".loc
    override val forward: String get() = "Forward".loc
    override val cut: String get() = "Cut".loc
    override val copy: String get() = "Copy".loc
    override val paste: String get() = "Paste".loc
    override val selectAll: String get() = "Select all".loc
    override val nothingSelected: String get() = "Nothing is selected".loc
    override val allSelected: String get() = "All of it is selected".loc
    override val nothingToSelect: String get() = "There is no text yet".loc
    override val nothingToPaste: String get() = "No text was copied".loc
    override val nothingToCopy: String get() = "This has no value to copy".loc
    override val valuesDiffer: String get() = "The things chosen have different values".loc
    override val nothingCopied: String get() = "Nothing is copied".loc
    override val onlyRead: String get() = "This is only read".loc
    override val doesntFit: String get() = "What was copied doesn’t fit here".loc
    override val hiddenText: String get() = "Hidden text is not copied".loc
    override val menu: String get() = "The menu: new, open, save and close".loc
    override val mixed: String get() = "Mixed".loc
    override val more: String get() = "More".loc
    override val nothingToUndo: String get() = "Nothing to undo".loc
    override val nothingToRedo: String get() = "Nothing to redo".loc
    override val nothingBack: String get() = "Nothing to go back to".loc
    override val nothingForward: String get() = "Nothing to go forward to".loc
    override val atTheTop: String get() = "Already at the top".loc
    override val openADrive: String get() = "Open a drive first".loc
    override val chooseFileFirst: String get() = "Choose a file first".loc
    override val chooseDirectoryFirst: String get() = "Choose a directory first".loc
    override val answerFirst: String get() = "Answer the question first".loc
    override val writeFirst: String get() = "Write something first".loc
    override val pickADay: String get() = "Pick a day first".loc
    override val pickBothDays: String get() = "Pick the first and the last day".loc
    override val lastColumn: String get() = "The only column left".loc
    override val none: String get() = "None".loc
    override val remove: String get() = "Remove".loc
    override val search: String get() = "Search".loc
    override val view: String get() = "View".loc
    override val loading: String get() = "Loading".loc
    override val loadFromFile: String get() = "Load from file…".loc
    override val backToDefault: String get() = "Back to the default".loc
    override val nothingByThatName: String get() = "Nothing by that name".loc
    override val min: String get() = "min".loc
    override val max: String get() = "max".loc
    override val range: String get() = "Range".loc
    override val keepProportions: String get() = "Keep proportions".loc
    override val proportionsKept: String get() = "Proportions kept".loc
    override val colour: String get() = "Colour".loc
    override val pickFromScreen: String get() = "Pick a colour from the screen".loc
    override val brightness: String get() = "Strength and light".loc
    override val hue: String get() = "Hue".loc
    override val opacity: String get() = "Opacity".loc
    override val intensity: String get() = "Intensity".loc
    override val notAColour: String get() = "This is no colour".loc
    override val pressKeys: String get() = "Press the keys".loc
    override val anchors: List<String>
        get() = listOf(
            "Top left".loc,
            "Top".loc(context = "a side"),
            "Top right".loc,
            "Left".loc(context = "a side"),
            "Centred".loc,
            "Right".loc(context = "a side"),
            "Bottom left".loc,
            "Bottom".loc(context = "a side"),
            "Bottom right".loc,
        )
    override val picked: String get() = "Picked".loc
    override val swapViews: String get() = "Swap with the main view".loc
    override val expandView: String get() = "Make this the main view".loc
    override val move: String get() = "Move".loc
    override val retry: String get() = "Try again".loc
    override val stop: String get() = "Stop".loc
    override val working: String get() = "Working".loc
    override val earlier: String get() = "Earlier".loc
    override val dismiss: String get() = "Dismiss".loc
    override val dismissEnded: String get() = "Dismiss ended".loc
    override val version: String get() = "Version".loc
    override val copyAbout: String get() = "Copy the name and version".loc
    override val licences: String get() = "Third-party licences".loc
    override val nothingRunning: String get() = "Nothing is running".loc
    override val searchEverything: String get() = "Search commands and files".loc
    override val chooses: String get() = "choose".loc(context = "what the arrow keys do")
    override val runs: String get() = "run".loc(context = "what Enter does to a command")
    override val closes: String get() = "close".loc(context = "what Escape does")
    override val ok: String get() = "OK".loc
    override val today: String get() = "Today".loc
    override val notADate: String get() = "This is no date".loc
    override val previousMonth: String get() = "The month before".loc
    override val nextMonth: String get() = "The month after".loc
    override val previousYear: String get() = "The year before".loc
    override val nextYear: String get() = "The year after".loc
    override val months: List<String>
        get() = listOf(
            "Jan".loc(context = "a month, cut short"),
            "Feb".loc(context = "a month, cut short"),
            "Mar".loc(context = "a month, cut short"),
            "Apr".loc(context = "a month, cut short"),
            "May".loc(context = "a month, cut short"),
            "Jun".loc(context = "a month, cut short"),
            "Jul".loc(context = "a month, cut short"),
            "Aug".loc(context = "a month, cut short"),
            "Sep".loc(context = "a month, cut short"),
            "Oct".loc(context = "a month, cut short"),
            "Nov".loc(context = "a month, cut short"),
            "Dec".loc(context = "a month, cut short"),
        )
    override val weekdays: List<String>
        get() = listOf(
            "M".loc(context = "Monday's first letter"),
            "T".loc(context = "Tuesday's first letter"),
            "W".loc(context = "Wednesday's first letter"),
            "T".loc(context = "Thursday's first letter"),
            "F".loc(context = "Friday's first letter"),
            "S".loc(context = "Saturday's first letter"),
            "S".loc(context = "Sunday's first letter"),
        )
    override val feedback: String get() = "Give feedback".loc
    override val feedbackKind: String get() = "Type".loc
    override val chooseKind: String get() = "Choose a type first".loc
    override val feedbackKinds: List<String> get() = listOf("Bug".loc, "Feature request".loc, "Question".loc, "General".loc)
    override val feedbackAsks: List<String>
        get() = listOf(
            "What went wrong, and what did you expect?".loc,
            "What would you like to do?".loc,
            "What would you like to know?".loc,
            "What would you like to say?".loc,
        )
    override val vibe: String get() = "Vibe".loc
    override val vibes: List<String>
        get() = listOf(
            "Very unhappy".loc,
            "Unhappy".loc,
            "Neutral".loc,
            "Happy".loc,
            "Very happy".loc,
            "Confused".loc,
        )
    override val anotherEmoji: String get() = "Another emoji".loc
    override val files: String get() = "Files".loc
    override val attachFiles: String get() = "Attach files".loc
    override val tooBigToSend: String get() = "Too big to send".loc
    override val attachDocument: String get() = "Attach the document".loc
    override val saveFeedback: String get() = keepingFeedback
    override val submitFeedback: String get() = "Submit feedback".loc
    override val goTo: String get() = "Go to".loc
    override val fileOrder: String get() = "In its own order".loc
    override val allColumns: String get() = "All columns".loc
    override val newTab: String get() = "New tab".loc
    override val openDocuments: String get() = "Open documents".loc
    override val newDocument: String get() = "New".loc
    override val closeOthers: String get() = "Close others".loc
    override val closeRight: String get() = "Close to the right".loc
    override val copyPath: String get() = "Copy path".loc
    override val reveal: String get() = "Show in the file manager".loc
    // A tab's tip, but where the parts have a phone's sizes the menu's first entry and the title there.
    override val home: String get() = (if (InterfaceLook.touch) "Home" else "Start").loc(context = "where a program starts")
    override val undo: String get() = "Undo".loc
    override val redo: String get() = "Redo".loc
    override val undoHistory: String get() = "Undo several".loc
    override val redoHistory: String get() = "Redo several".loc
    override val minimise: String get() = "Minimise".loc
    override val maximise: String get() = "Maximise".loc
    override val putBack: String get() = "Put back".loc
    override val searchSettings: String get() = "Search settings".loc
    override val resetPage: String get() = "Restore defaults".loc
    override val preferences: String get() = "Preferences".loc
    override val recent: String get() = "Recent".loc
    override val nothingRecent: String get() = "Nothing opened yet".loc
    override val findIt: String get() = "Find it".loc
    override val rename: String get() = "Rename".loc
    override val noOptions: String get() = "No options".loc
    override val on: String get() = "On".loc
    override val off: String get() = "Off".loc
    override val gridOpacity: String get() = "Grid opacity".loc
    override fun missing(path: String): String = "Missing: {path}".loc("path" to path)
    override val howManyButtons: String get() = "How many buttons do you want?".loc
    override val slickOrClicky: String get() = "Slick keeps the action bar to its tools. Clicky adds buttons for hide, isolate and delete.".loc
    override val slick: String get() = "Slick".loc
    override val clicky: String get() = "Clicky".loc
    override val dropToOpen: String get() = "Drop a file anywhere to open it".loc
    override val chooseFile: String get() = "Choose a file".loc
    override val save: String get() = "Save".loc
    override val chooseDirectory: String get() = "Choose directory".loc
    override val newDirectory: String get() = "New directory".loc
    override val upDirectory: String get() = "Up a directory".loc
    override val searchDirectory: String get() = "Search this directory".loc
    override val readAgain: String get() = "Read the directory again".loc
    override val showHiddenFiles: String get() = "Show hidden files".loc
    override val hideHiddenFiles: String get() = "Hide hidden files".loc
    override val thisComputer: String get() = "This computer".loc
    override val directoryOrFile: String get() = "A directory or file".loc
    override val fileName: String get() = "File name".loc
    override val nameTheFile: String get() = "Name the file".loc
    override val allFiles: String get() = "All files".loc
    override val name: String get() = "Name".loc
    override val modified: String get() = "Modified".loc
    override val size: String get() = "Size".loc
    override val readingDirectory: String get() = "Reading the directory…".loc
    override val emptyDirectory: String get() = "This directory is empty".loc
    override val onlyHiddenFiles: String get() = "Only hidden files are here".loc
    override val keepIt: String get() = "Keep it".loc
    override val replace: String get() = "Replace".loc
    override val dontAskAgain: String get() = "Don't ask again".loc
    override val notNow: String get() = "Not now".loc
    override val guide: String get() = "Guide".loc
    override val viewCube: String get() = "View cube".loc
    override val cubeFaces: List<String>
        get() = listOf(
            "Front".loc,
            "Back".loc,
            "Right".loc(context = "a side"),
            "Left".loc(context = "a side"),
            "Top".loc(context = "a side"),
            "Bottom".loc(context = "a side"),
        )
    override fun alreadyThere(file: String): String = "{file} is already there. Replace it?".loc("file" to file)
    override fun cannotRead(directory: String?, why: String): String = "{directory} can't be read: {why}".loc("directory" to (directory ?: "The drives".loc), "why" to why)
    override fun backTo(what: String): String = "Back to {what}".loc("what" to what)
    override fun lock(what: String): String = "Lock {what}".loc("what" to what)
    override fun unlock(what: String): String = "Unlock {what}".loc("what" to what)
    override val notALight: String get() = "Three numbers, or a colour".loc
    override fun choose(what: String): String = "Choose {what}".loc("what" to what)
    override fun files(count: Int): String = "{count} file".loc(count, "{count} files")
    override fun isOutside(path: String, directory: String): String = "{path} is outside {directory}".loc("path" to path, "directory" to directory)
    override fun noPath(text: String): String = "{text} is no path".loc("text" to text)
    override fun noneOfThatKind(kinds: String): String = "No {kinds} files here".loc("kinds" to kinds)
    override fun nothingAt(path: String): String = "There is no directory or file at {path}".loc("path" to path)
    override fun nothingLike(name: String): String = "Nothing here is named like “{name}”".loc("name" to name)
    override fun openTypes(program: String, types: String): String = "Make {program} open {types} files when you double-click them?".loc("program" to program, "types" to types)
    override fun openThemWith(program: String): String = "Open them with {program}".loc("program" to program)
    override fun besides(what: String): String = "Beside {what}".loc("what" to what)
    override fun close(what: String): String = "Close {what}".loc("what" to what)
    override fun edit(what: String): String = "Edit {what}".loc("what" to what)
    override fun jobs(count: Int): String = "{count} job".loc(count, "{count} jobs")
    override fun inApp(app: String): String = "in {app}".loc("app" to app)
    override fun unlink(what: String): String = "Unlink from {what}".loc("what" to what)
    override fun remove(what: String): String = "Remove {what}".loc("what" to what)
    override fun rangeOf(what: String): String = "Range of {what}".loc("what" to what)
    override fun fold(what: String): String = "Fold {what}".loc("what" to what)
    override fun unfold(what: String): String = "Unfold {what}".loc("what" to what)
    override fun show(what: String): String = "Show {what}".loc("what" to what)
    override fun hide(what: String): String = "Hide {what}".loc("what" to what)
    override fun moreWays(what: String): String = "More ways to {what}".loc("what" to inSentence(what))
}

/** The shared parts' own words, in the program's language. */
val dittoWords: DittoWords get() = DittoWordsInLanguage
