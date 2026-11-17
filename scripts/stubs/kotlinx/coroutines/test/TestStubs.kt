package kotlinx.coroutines.test

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers

/** LOCAL VERIFICATION STUB ONLY: stands in for kotlinx-coroutines-test's Main-dispatcher helpers (not downloadable here). */
fun UnconfinedTestDispatcher(): CoroutineDispatcher = Dispatchers.Unconfined
fun Dispatchers.setMain(dispatcher: CoroutineDispatcher) {}
fun Dispatchers.resetMain() {}
