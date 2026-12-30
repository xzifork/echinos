package io.github.xzifork.echinos.testutil

/** Waits up to 10 s until [condition], which other threads bring about, holds. */
fun awaitTrue(message: String, condition: () -> Boolean) {
    val deadline = System.currentTimeMillis() + 10_000
    while (!condition()) {
        check(System.currentTimeMillis() < deadline) { "Timed out waiting: $message" }
        Thread.sleep(10)
    }
}
