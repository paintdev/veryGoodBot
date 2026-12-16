package de.kizzyjune

import java.security.SecureRandom

// import gb.paintdev.privateFun (also sometimes)

object privateFun {
    private val secran = SecureRandom()

    fun theCoolStuff(): String {
        return when (secran.nextInt(Byte.MIN_VALUE.toInt(), Byte.MAX_VALUE.toInt() + 1)) {
            Byte.MIN_VALUE.toInt() -> "I farted"
            -127 -> "poop"
            -126 -> "This is the cool stuff generator 69420!\nIt will make lots of cool shit"
            -125 -> "Nintendo Switch detected 🤣🤣🤣🤣🤣🤣🤣🤣🤣🤣"
            else -> if (secran.nextBoolean()) "Yes" else "NOOOOOOOOOOOOOOOOOOOOOOOOOOO"
        }
    }
}