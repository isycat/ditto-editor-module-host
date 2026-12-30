package toolkit.appshell.update

// Sweden writes a date as machines do.
internal actual fun dateToday(): String = js("new Date().toLocaleDateString('sv')")
