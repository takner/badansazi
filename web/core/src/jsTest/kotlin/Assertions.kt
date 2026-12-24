package org.junit.Assert

fun assertEquals(a: Any?, b: Any?) = assertEquals("", a, b)
fun assertEquals(message: String, a: Any?, b: Any?) {
    check(a == b) { "$message expected $a, got $b" }
}
fun assertEquals(a: Double, b: Double, delta: Double) = check(kotlin.math.abs(a - b) <= delta)
fun assertNotEquals(a: Any?, b: Any?) = check(a != b)
fun assertTrue(value: Boolean) = check(value)
fun assertTrue(message: String, value: Boolean) = check(value) { message }
fun assertFalse(value: Boolean) = check(!value)
fun assertFalse(message: String, value: Boolean) = check(!value) { message }
fun assertNull(value: Any?) = check(value == null)
fun assertNotNull(value: Any?) = check(value != null)
fun assertNull(message: String, value: Any?) = check(value == null) { message }
