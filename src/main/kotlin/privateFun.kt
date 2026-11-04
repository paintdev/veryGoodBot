package de.kizzyjune

import java.security.SecureRandom

// import gb.paintdev.privateFun (also sometimes)

object privateFun {
    fun theCoolStuff(): String {
        val secran = SecureRandom()
        return when (secran.nextInt(Byte.MIN_VALUE.toInt(), Byte.MAX_VALUE.toInt() + 1)) {
            Byte.MIN_VALUE.toInt() -> "I farted"
            -127 -> "poop"
            -126 -> "This is the cool stuff generator 69420!\nIt will make lots of cool shit"
            -125 -> "Nintedo Switch detected �不�不�不�不�不�不�不�不�不"
            else -> if (secran.nextBoolean()) "Yes" else "NOOOOOOOOOOOOOOOOOOOOOOOOOOO"
        }
    }
}