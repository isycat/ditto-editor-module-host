package toolkit.ui

/** Where a command a person chose that failed is said: the application's console. */
fun interface CommandFailures {
    fun failed(message: String, failure: Exception)
}
