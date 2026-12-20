package dev.shino.nasflow

internal enum class SortField(val label: String) {
    NAME("名称"), ADDED("添加时间"), MODIFIED("修改时间")
}

internal data class PhotoOrder(val field: SortField = SortField.MODIFIED, val descending: Boolean = true) {
    fun comparator(): Comparator<Photo> {
        val names = Comparator<Photo> { a, b -> compareNames(a.name, b.name) }
        val ascending = when (field) {
            SortField.NAME -> names
            SortField.ADDED -> compareBy<Photo> { it.added }.then(names)
            SortField.MODIFIED -> compareBy<Photo> { it.modified }.then(names)
        }
        return if (descending) ascending.reversed() else ascending
    }
}

// Compare digit runs without parsing them into bounded integers: IMG_2 before IMG_10.
private fun compareNames(a: String, b: String): Int {
    var i = 0
    var j = 0
    while (i < a.length && j < b.length) {
        if (a[i] in '0'..'9' && b[j] in '0'..'9') {
            while (i < a.length && a[i] == '0') i++
            while (j < b.length && b[j] == '0') j++
            val startA = i
            val startB = j
            while (i < a.length && a[i] in '0'..'9') i++
            while (j < b.length && b[j] in '0'..'9') j++
            val length = (i - startA).compareTo(j - startB)
            if (length != 0) return length
            for (k in 0 until i - startA) {
                val digit = a[startA + k].compareTo(b[startB + k])
                if (digit != 0) return digit
            }
        } else {
            val result = a[i++].uppercaseChar().compareTo(b[j++].uppercaseChar())
            if (result != 0) return result
        }
    }
    val remaining = (a.length - i).compareTo(b.length - j)
    return if (remaining != 0) remaining else a.compareTo(b)
}
