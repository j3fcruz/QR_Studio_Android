package androidx.lifecycle

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/**
 * LOCAL VERIFICATION STUB ONLY (scripts/verify-pure.sh). The real androidx.lifecycle ViewModel is not available without Gradle;
 * this lets the app module's ViewModel sources compile and run on the plain JVM. viewModelScope here is Unconfined, not Main.immediate.
 */
abstract class ViewModel { val stubScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined) }

val ViewModel.viewModelScope: CoroutineScope get() = stubScope
