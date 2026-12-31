# Porting from Swift to Kotlin

HealthLog for Android is the iPhone app in another language: same structure, same names, same texts, same behaviour, taken file by file from the iOS source at the commit in `port/ios-ref`. This is the rulebook. When a mistake shows up twice, change the rule here and redo the files it touched, not each file by hand.

The Kotlin below is not typed into this page. It is cut out of `testing/src/test/kotlin/dev/healthlog/android/porting`, where it compiles and has tests. Change it there, then run `python3 port/examples.py`.

## Ground rules

1. **One Swift file becomes one Kotlin file** with the same name in the matching folder. `MedicationsStore+CRUD.swift` becomes `MedicationsStore+CRUD.kt`. Types, functions, properties and enum cases keep their names, spelling and order, enum cases also keep their lower case.
2. **Transfer, do not improve.** No renaming, no merging, no shortcut, no "while I am here". Later iOS changes are applied to this code by position. That works only while both sides look alike.
3. **Read the Swift comments.** They hold the reasons. Carry over the ones that explain behaviour, short, in English.
4. **Nothing disappears silently.** What a Kotlin file leaves out gets a line `// omitted: name: reason`. What is here under another name or in another place gets `// inlined: name: where`. The two are not the same: `omitted` takes the body of that name out of the comparison, `inlined` only excuses the name, and every fact in the body still has to be found. `port-drift` compares the declared names and the facts of the file, also the private ones: identifiers, texts, paths, curves with their numbers, sizes, the building blocks a view is made of, and feedback, sheets, menus and states by their number. So are measures and text styles with a name: a file that sets `HLSpace.sm` in three places and has it once here reads "HLSpace.sm 1 of 3". It fails otherwise and prints the name to write, and a line without a name or a reason fails as well.
5. **Where Android has to differ,** write the reason next to the code and in the note column of `port/map.tsv`.
6. **No Material components, no Apple fonts, no SF Symbols,** no library that contains them. `port/forbidden.py` checks it. Foundation draws everything.

### Finishing a file

```
python3 port/portmap.py --ios <checkout> done HealthLog/Util/HLNumberFormat.swift
python3 port/portmap.py --ios <checkout> check
```

`port/scope.txt` names every Swift file of the app: with a row now, or later with a package. A file it does not know is an error.

`done` on a file whose Swift changed needs a change in its Kotlin files, counted against `main`. If the change means nothing here, say so: `done --unchanged "reason" <file>`, and the reason goes into the note. `check --base <ref>` finds a row that was settled without either.

A Kotlin file without a row is an error too: it has no counterpart in Swift only if `port/android-only.txt` says why.

### Following a release

1. Point `port/ios-ref` at the new release and run `check`. It names every file in scope that came, went or changed, and the numbers in `scope.txt` that no longer fit. A file of a later package is only counted.
2. Run `strings.py` and `tokens.py`. They stop where iOS does something they do not know, and that is a change to transfer as well: the second pair of colours for more contrast came in this way and in no Swift file.
3. Transfer each file from three texts side by side: the old Swift, the new Swift, the Kotlin of today. Only the difference is written. What a branch for a later area has transferred already is taken from there word for word.
4. Settle with `done --base <last commit of the release before>`. Without it a file that changed for the release before counts as changed for this one.
5. Run `tools/values.sh <checkout>`: every value from Swift, computed again. Then `check`. A stub that no longer compiles there names a dependency that is new.
6. Look at the captures `accepted.py check` names, and at no others.

What a release changed and Android does not have yet stands in `port/behind.tsv`, one line a file, each with its exact path and the checksum of both sides. The list says what is missing, it settles nothing. `check` fails when a file is behind and not listed, when a listed file changes on either side, when a settled one is still listed, and when a line is new or altered against `main`: the list only gets shorter. So whoever touches a listed file transfers what is missing there first, settles it with `done`, and runs `behind`, which takes the settled lines out. Colours, strings and the names of the Swift tests are never listed.

A row is `open`, `ported`, `adapter` (same interface, written for Android), `deferred` (a later package) or `dropped` (no counterpart). The last three need a reason. `<checkout>` is the iOS repository at the commit in `port/ios-ref`.

## Where a file goes

| Swift folder | Module | Package below `dev.healthlog.android` |
|---|---|---|
| `Models`, `Util`, `Pharmacokinetics`, `WidgetShared` | `:core` | `models`, `util`, … |
| `Repositories`, `Cache`, `Stores`, network and session in `Services` | `:data` | `repositories`, `cache`, `stores`, `services` |
| `DesignSystem`, models that carry a `Color` | `:designsystem` | `designsystem`, `models` |
| `Screens/Medications` | `:feature:medications` | `screens.medications` |
| `Screens/Charts`, `Screens/Insights`, `Screens/Labs`, `Screens/Imaging` | `:feature:charts` | `screens.charts`, `screens.insights`, `screens.labs`, `screens.imaging` |
| `Screens/Onboarding` | `:feature:signin` | `screens.onboarding` |
| `Screens/Settings` | `:feature:settings` | `screens.settings` |
| `Screens/Coach`, `Screens/Sharing`, `Screens/Search`, `ShareWithClinicianScreen` | `:feature:coach` | `screens.coach`, `screens.sharing`, `screens.search`, `screens.settings.sub` |
| `Screens/Mood`, `Screens/MentalHealth`, `Screens/Cycle` | `:feature:wellbeing` | `screens.mood`, `screens.mentalhealth`, `screens.cycle` |
| `Screens/Workouts`, `Screens/Nutrition`, `Screens/PersonalRecords`, `Screens/Achievements` | `:feature:movement` | `screens.workouts`, `screens.nutrition`, `screens.personalrecords`, `screens.achievements` |
| `App`, `Screens/Capture` | `:app` | `app`, `screens.capture` |
| Keychain, browser sign-in, notifications, background, health data | `:platform` | `services` |
| nothing: Health Connect to the server, the code of the separate sync app | `:core-sync` | `dev.healthlog.sync` |

`port/map.tsv` names the target of every file. Dependencies point one way: `:core`, then `:data` and `:designsystem`, then `:platform` and the features, then `:app`. `:core-sync` stands beside them and only `:platform` reads it. `:feature:signin` may read `:feature:settings`, because the setup asks for fields of the profile; the other way is closed. `:core` has no Android import. If a protocol and its implementation sit in one Swift file, the protocol goes to `:core` and the implementation to `:platform`. `internal` in Swift spans the whole app; where that crosses a module here, it becomes `public`.

## Same look, different effect

These compile, run and are wrong. Go through the list for every file.

| Swift | Looks the same in Kotlin | Do this |
|---|---|---|
| `struct`, `mutating`, `inout` | a `class` with `var` is shared, a change shows up in two places | `data class` with `val` only, change with `copy()`, lists as `List` |
| `x.rounded()` | `roundToInt()` and `Math.round` send -2.5 to -2, `round()` sends 2.5 to 2 | `x.rounded()` from `util` |
| `"\(double)"` in an id or a key | 1780000000 prints as `1.78E9` | `double.swiftDescription()` |
| `Int` | 64 bits there, 32 here, and it wraps instead of stopping | `Long` for bytes, milliseconds, versions and server totals |
| `Int(x)` | NaN becomes 0 and large values are cut off | transfer `Int(safeServer:)` where Swift uses it, else check first |
| `.now`, `Date()` | `Instant.now()` cannot be replayed | `HLClock.now()`, as default of the same parameter |
| `Calendar.current`, `.current` zone | | `HLClock.zone()`, the zone of the profile: everything recorded is asked for and shown in it. `HLClock.deviceZone()` only for what belongs to the phone, its alarms; `Calendar` from `util` keeps the lines alike |
| `date(bySettingHour:)`, a time the clocks skip | `atZone` moves it an hour on | `calendar.dateBySettingTime(…)`, which ends at the gap like iOS |
| `text.split(separator: ":")` | `split` keeps empty parts, "08::00" has three | `splitOmittingEmpty` |
| `Int(text)` | `toInt()` also reads other digits and stops at 32 bits | `text.swiftInt()` |
| `date(byAdding: .day)` | `plus(24 hours)` is wrong twice a year | `ZonedDateTime.plusDays` |
| `addingTimeInterval(86400)` | | `Instant.plusSeconds`, it really means seconds |
| `max(by:)`, `min(by:)` | with several equal ones both keep the first, as `maxByOrNull` and `minByOrNull` do; a `reduce` with `>=` keeps the last | `maxByOrNull { }` |
| first day of the week | Monday or Sunday by language | `WeekFields.of(locale)` |
| `String(format: "%.1f", x)` | `"%.1f".format(x)` writes a comma in German | `String.format(Locale.ROOT, …)` |
| `text.count`, `prefix(n)` | UTF-16 units, an emoji counts double | `BreakIterator.getCharacterInstance()` where a limit counts |
| `UUID().uuidString` | upper case there, lower case here | `.uppercase()` |
| `Dictionary`, `Set` | keep the order of insertion here and hide a missing sort | sort where Swift sorts, never rely on the order |
| `Data` in a type with `==` | `ByteArray` compares by identity | `okio.ByteString` |
| `try?` around `await` | swallows the cancellation, the coroutine goes on | `tryOrNull { }` |
| `Task { }` in a button | `rememberCoroutineScope().launch` ends with the page | `Task { }` from `util` |
| `.onChange(of: x)` | `LaunchedEffect(x)` also runs for the first value | `OnChange(x) { old, new -> }` |
| overloads told apart by label: `percent(fraction:)` and `percent(_:)` | the same types, so the wrong one is called | the label joins the name: `percentFraction(…)` |
| `switch` over an enum | `else` hides a case added later | `when` without `else` |
| `.padding().background()` | modifiers apply from the outside in, not from the inside out | reverse the chain: `Modifier.background(…).padding(…)` |
| `.disabled(true)` on a container | reaches every control inside | pass `enabled` to each control |

## Language

| Swift | Kotlin |
|---|---|
| `guard let a else { return b }` | `val a = a ?: return b` |
| `defer { … }` | `try { … } finally { … }` around the rest |
| `enum` with values | `sealed interface`, cases with an upper case first letter, `data object` for the ones without values |
| `enum X: String` | `enum class X(override val rawValue: String) : RawRepresentable`; `X(rawValue:)` is `X.entries.fromRawValue(…)` |
| `extension X { func f() }` | an extension function in the file of the same name; members of `X` it needs become `internal` |
| `static let`, `static func` | `companion object` |
| `[weak self]` | not needed |
| `a &+= 1` | `a += 1`, Kotlin always wraps |
| `OSAllocatedUnfairLock`, `Mutex` | `synchronized`, or `@Volatile` for one value |
| `UserDefaults` | the interface of the same name in `util` |
| `HLLog.api.warning("… \(id, privacy: .private)")` | the same call without the private value |
| `String(localized: "key \(x)")` in `:core` and `:data` | `localized("key %@", x)` |

## Stores: Observation

`@Observable` is Compose state, property by property, so a screen redraws for exactly what it read. `@ObservationIgnored` is a plain `var`. Stores belong to the main actor: call their `suspend` functions from `LaunchedEffect` or `Task`, never from another dispatcher.

```swift
@MainActor
@Observable
public final class HLSheetActionRunner {
    public private(set) var isRunning = false
    public func run(_ action: HLSheetAction) async -> Bool {
        guard !isRunning, action.isEnabled else { return false }
        isRunning = true
        defer { isRunning = false }
        return await action.perform()
    }
}
```

<!-- example: testing/src/test/kotlin/dev/healthlog/android/porting/ObservationExample.kt#observation -->
```kotlin
class HLSheetAction(val isEnabled: Boolean, val perform: suspend () -> Boolean)

class HLSheetActionRunner {
    var isRunning by mutableStateOf(false)
        private set

    suspend fun run(action: HLSheetAction): Boolean {
        if (isRunning || !action.isEnabled) return false
        isRunning = true
        try {
            return action.perform()
        } finally {
            isRunning = false
        }
    }
}
```

### Tasks a store keeps

A `Task` started on the main actor waits until its caller has returned. The code below depends on it: a task that ran at once would clear its handle before the handle is stored, and no reload would start again. That is why `Task` uses `Dispatchers.Main` and not `Main.immediate`.

<!-- example: testing/src/test/kotlin/dev/healthlog/android/porting/ObservationExample.kt#task -->
```kotlin
class ForegroundReload(private val load: suspend () -> Unit) {
    // @ObservationIgnored: a plain property, nothing redraws when it changes.
    private var lastForegroundLoadAt: Instant? = null
    internal var foregroundRevalidationTask: Job? = null
        private set

    fun startForegroundRevalidation(now: Instant = HLClock.now()): Job? {
        foregroundRevalidationTask?.let { return it }
        if (!shouldRunForegroundLoad(now)) return null
        val task = Task {
            load()
            lastForegroundLoadAt = now
            foregroundRevalidationTask = null
        }
        foregroundRevalidationTask = task
        return task
    }

    private fun shouldRunForegroundLoad(now: Instant): Boolean {
        val last = lastForegroundLoadAt ?: return true
        return Duration.between(last, now) >= foregroundRevalidateThrottle
    }

    private companion object {
        val foregroundRevalidateThrottle: Duration = Duration.ofSeconds(30)
    }
}
```

### Signing out

A store that holds account data implements `LogoutClearable`. `clearOnLogout()` leaves it as a new instance would be, cancels its tasks and may run twice. Each store gets a test with `assertClearsEverything`, which also fails when a field added later is missing from the test. The account-wipe guard in `:app` finds stores without the interface.

## Actors

An actor is a class whose state is only touched on its own dispatcher with one lane. Like an actor, it lets other calls in at every suspension, so check again after each `await` what you checked before, wherever Swift does. Do not use a `Mutex`: it stays closed during the `await` and locks up on a call to itself.

In Swift, waiting for `task.value` goes on when the waiting task is cancelled. `await()` ends at once. Where that matters, as here, it needs `NonCancellable`.

```swift
public actor SWRCoordinator {
    private var inflight: [String: Task<any Sendable, Error>] = [:]
    private func revalidateSingleFlight<T>(_ key: CacheKey, fetch: …) async throws -> T {
        if let existing = inflight[hash] { return try await existing.value as! T }
        let task = Task { try await fetch() }
        inflight[hash] = task
        defer { inflight[hash] = nil }
        return try await task.value
    }
}
```

<!-- example: testing/src/test/kotlin/dev/healthlog/android/porting/ActorExample.kt#actor -->
```kotlin
class SWRCoordinator(dispatcher: CoroutineDispatcher = Dispatchers.Default) {
    private val isolation = dispatcher.limitedParallelism(1)
    private val tasks = CoroutineScope(SupervisorJob() + isolation)
    private val inflight = mutableMapOf<String, Deferred<Any>>()

    suspend fun <T : Any> revalidateSingleFlight(key: String, fetch: suspend () -> T): T = withContext(isolation) {
        val existing = inflight[key]
        if (existing != null) {
            @Suppress("UNCHECKED_CAST")
            return@withContext withContext(NonCancellable) { existing.await() } as T
        }
        val task = tasks.async { fetch() }
        inflight[key] = task
        try {
            withContext(NonCancellable) { task.await() }
        } finally {
            inflight.remove(key)
        }
    }

    // nonisolated: touches no state, so it needs no hop.
    fun describe(key: String): String = "swr:$key"
}
```

## Async sequences

`AsyncStream` with a task inside and a cancel in `onTermination` is a cold `Flow`. A stream many places listen to (`inflightCounts`, `isOnlineStream`) is a `StateFlow`.

<!-- example: testing/src/test/kotlin/dev/healthlog/android/porting/AsyncSequenceExample.kt#stream -->
```kotlin
sealed interface SWRState<out T> {
    data object Empty : SWRState<Nothing>
    data class Cached<out T>(val value: T) : SWRState<T>
    data class Fresh<out T>(val value: T) : SWRState<T>
    data class Failed<out T>(val error: String, val lastKnown: T?) : SWRState<T>
}

fun <T : Any> observe(cached: suspend () -> T?, fetch: suspend () -> T): Flow<SWRState<T>> = flow {
    val known = cached()
    emit(if (known != null) SWRState.Cached(known) else SWRState.Empty)
    val state = try {
        SWRState.Fresh(fetch())
    } catch (cancellation: CancellationException) {
        throw cancellation
    } catch (error: Exception) {
        SWRState.Failed(error.message.orEmpty(), lastKnown = known)
    }
    emit(state)
}
```

`for await` often has a `continue` and a `return` in its body. `collect` can only do the first. `takeWhile` can do both: `true` goes on, `false` ends the loop.

<!-- example: testing/src/test/kotlin/dev/healthlog/android/porting/AsyncSequenceExample.kt#for-await -->
```kotlin
class MedicationsLoader(private val sessionIsCurrent: () -> Boolean) {
    var medications by mutableStateOf(emptyList<String>())
        private set
    var isLoading by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    var mutationGeneration = 0L

    suspend fun load(medications: Flow<SWRState<List<String>>>, compliance: suspend () -> Unit) {
        val loadGeneration = mutationGeneration
        // async let: both run at once, and both are finished when this returns.
        coroutineScope {
            val medsStream = async { consumeMeds(medications, loadGeneration) }
            val complianceStream = async { compliance() }
            medsStream.await()
            complianceStream.await()
        }
    }

    private suspend fun consumeMeds(stream: Flow<SWRState<List<String>>>, loadGeneration: Long) {
        stream.takeWhile { state ->
            if (!sessionIsCurrent()) return@takeWhile false // return
            when (state) {
                is SWRState.Empty -> isLoading = true
                is SWRState.Cached -> {
                    if (mutationGeneration != loadGeneration) return@takeWhile true // continue
                    medications = state.value
                }
                is SWRState.Fresh -> {
                    isLoading = false
                    error = null
                    if (mutationGeneration != loadGeneration) return@takeWhile true
                    medications = state.value
                }
                is SWRState.Failed -> {
                    isLoading = false
                    error = state.error
                }
            }
            true
        }.collect()
    }
}
```

| Swift | Kotlin |
|---|---|
| `async let a = f()` | `coroutineScope { val a = async { f() } … }` |
| `withTaskGroup` with a limit of 4 | `coroutineScope` with `launch` and `Semaphore(4).withPermit` |
| `Task.isCancelled` | `currentCoroutineContext().isActive` |
| `try? await Task.sleep(for:)`, then `guard !Task.isCancelled` | `delay(…)` alone, a cancellation ends the coroutine there |
| `Task.detached`, `@concurrent` | `withContext(Dispatchers.Default)` |
| `@TaskLocal` | an element of the `CoroutineContext`; where code that does not suspend reads it, a `ThreadLocal` with `asContextElement`, see `DataChangeEpoch`. `Task { }` takes it along, as in Swift |

## Codable

Three cases, in this order:

1. **No `init(from:)` in Swift:** `@Serializable data class`, optionals with `= null`, renamed keys with `@SerialName`, dates as `WireDate`. See `models/MedicationDoseHistory.kt`.
2. **An enum the server fills:** never `@Serializable enum class`, one new value would take the whole list with it. Either the field stays a `String` with a computed property beside it, if iOS does that, or the enum names a tolerant serializer. The tolerant guard in `:app` finds the rest.

<!-- example: testing/src/test/kotlin/dev/healthlog/android/porting/CodableExample.kt#tolerant-enum -->
```kotlin
@Serializable(with = LabRangeStatus.Serializer::class)
enum class LabRangeStatus(override val rawValue: String) : RawRepresentable {
    inRange("in-range"),
    below("below"),
    above("above"),
    unknown("unknown"),
    ;

    object Serializer : TolerantServerEnum<LabRangeStatus>(LabRangeStatus.entries, unknownFallback = unknown)
}
```

3. **A hand-written `init(from:)`:** transfer it line by line with `HandWrittenCodable`. Every `try?` in it is a decision someone made after a broken response, so every one comes along.

| Swift | Kotlin |
|---|---|
| `try c.decode(Int.self, forKey: .a)` | `c.decode<Int>("a")` |
| `try c.decodeIfPresent(Int.self, forKey: .a)` | `c.decodeIfPresent<Int>("a")` |
| `try? c.decodeIfPresent(Int.self, forKey: .a)` | `tryOrNull { c.decodeIfPresent<Int>("a") }` |
| `try c.decode(Date.self, forKey: .a)` | `c.decodeDate("a")` |
| `c.contains(.a)`, `try c.decodeNil(forKey: .a)` | `c.contains("a")`, `c.decodeNil("a")` |
| `try c.decodeLossyArray(Row.self, forKey: .a)` | `c.decodeLossyArray<Row>("a")` |

<!-- example: testing/src/test/kotlin/dev/healthlog/android/porting/CodableExample.kt#hand-written -->
```kotlin
/** Missing key, explicit null and a date are three different answers. */
sealed interface IntakeAnsweredSlot {
    data object Unstated : IntakeAnsweredSlot
    data object NoSlot : IntakeAnsweredSlot
    data class Slot(val instant: Instant) : IntakeAnsweredSlot

    companion object {
        fun decode(c: KeyedDecodingContainer, forKey: String): IntakeAnsweredSlot {
            if (!c.contains(forKey)) return Unstated
            if (c.decodeNil(forKey)) return NoSlot
            return tryOrNull { c.decodeDate(forKey) }?.let(::Slot) ?: Unstated
        }
    }
}

@Serializable(with = MedicationIntakeWireDTO.Serializer::class)
data class MedicationIntakeWireDTO(
    val id: String,
    val scheduledFor: WireDate,
    val takenAt: WireDate? = null,
    val skipped: Boolean = false,
    val syncVersion: Int? = null,
    val alreadyTaken: Boolean = false,
    val slot: IntakeAnsweredSlot = IntakeAnsweredSlot.Unstated,
) {
    internal object Serializer : HandWrittenCodable<MedicationIntakeWireDTO>("MedicationIntakeWireDTO") {
        override fun init(c: KeyedDecodingContainer) = MedicationIntakeWireDTO(
            id = c.decode<String>("id"),
            scheduledFor = c.decodeDate("scheduledFor"),
            takenAt = c.decodeDateIfPresent("takenAt"),
            skipped = c.decodeIfPresent<Boolean>("skipped") ?: false,
            syncVersion = tryOrNull { c.decodeIfPresent<Int>("syncVersion") },
            alreadyTaken = tryOrNull { c.decodeIfPresent<Boolean>("alreadyTaken") } == true,
            slot = IntakeAnsweredSlot.decode(c, "slotInstant"),
        )

        override fun encode(value: MedicationIntakeWireDTO, c: KeyedEncodingContainer) {
            c.encode(value.id, "id")
            c.encodeDate(value.scheduledFor, "scheduledFor")
            value.takenAt?.let { c.encodeDate(it, "takenAt") }
            c.encode(value.skipped, "skipped")
            c.encodeIfPresent(value.syncVersion, "syncVersion")
            if (value.alreadyTaken) c.encode(true, "alreadyTaken")
            when (value.slot) {
                is IntakeAnsweredSlot.Unstated -> Unit
                is IntakeAnsweredSlot.NoSlot -> c.encodeNil("slotInstant")
                is IntakeAnsweredSlot.Slot -> c.encodeDate(value.slot.instant, "slotInstant")
            }
        }
    }
}
```

## Views

A small view is a `@Composable` function with the parameters of its `init`, in the same order. The `Modifier` comes after the first parameter that has a default. `@ViewBuilder` closures become `@Composable () -> Unit`, an empty slot (`EmptyView`) is `null`. `LocalizedStringKey` and `Text` parameters become `String`: the caller resolves the text with `stringResource`.

<!-- example: testing/src/test/kotlin/dev/healthlog/android/porting/ViewExample.kt#view-builder -->
```kotlin
@Composable
fun HLCard(
    title: String? = null,
    modifier: Modifier = Modifier,
    trailing: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier = modifier.fillMaxWidth().background(Color.White, RoundedCornerShape(20.dp)).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (title != null) HLCardHeader(title, trailing)
        content()
    }
}

@Composable
private fun HLCardHeader(title: String, trailing: (@Composable () -> Unit)?) {
    if (LocalDynamicTypeSize.current.isAccessibilitySize) {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            HLCardTitle(title)
            trailing?.invoke()
        }
    } else {
        // HStack(alignment: .firstTextBaseline) with a Spacer: the title takes what the trailing part leaves.
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            HLCardTitle(title, Modifier.weight(1f).alignByBaseline())
            if (trailing != null) Row(Modifier.alignByBaseline()) { trailing() }
        }
    }
}

@Composable
private fun HLCardTitle(title: String, modifier: Modifier = Modifier) =
    BasicText(title, modifier.semantics { heading() }, TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 15.sp))
```

**A view whose rules are `static func`** keeps them in an `object` of its name, in `:core` where they need no Android: `object MedicationCard { fun computeNextDose(…) }` there, `fun MedicationCard(…)` in the feature module, both in the package of the screen. The file in `:core` has no function outside of an object, or both modules would define one class. So the rules can be held against the Swift values.

**A view with `@State` and private subviews** becomes a state class plus extensions. The class holds the `@State`, the extensions are the subviews. That keeps their order, and `MedicationDetailScreen+Sections.swift` has a file to go to.

<!-- example: testing/src/test/kotlin/dev/healthlog/android/porting/ViewExample.kt#state-class -->
```kotlin
/** The `@State` of `AddMedicationSheet`. Its private subviews are the extensions below, in the Swift order. */
class AddMedicationSheetState {
    var name by mutableStateOf("")
    val times = mutableStateListOf(ScheduleTimeRow(hour = 8))
    private var baseline: List<Any?>? = null

    val formFingerprint: List<Any?>
        get() = listOf(name, times.map { it.hour })
    val isDirty: Boolean
        get() = baseline?.let { it != formFingerprint } ?: false

    fun onAppear() {
        if (baseline == null) baseline = formFingerprint
    }
}

data class ScheduleTimeRow(val hour: Int, val id: UUID = UUID.randomUUID())

@Composable
fun AddMedicationSheet(state: AddMedicationSheetState = remember { AddMedicationSheetState().apply { onAppear() } }) {
    Column {
        state.scheduleSection()
        if (state.isDirty) BasicText("•", Modifier.testTag("sheet.dirty"))
    }
}

@Composable
private fun AddMedicationSheetState.scheduleSection() = HLCard {
    for ((index, row) in times.withIndex()) {
        key(row.id) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                BasicText("Time ${index + 1}: ${row.hour}", Modifier.weight(1f))
                if (times.size > 1) {
                    BasicText(
                        "Remove",
                        Modifier.testTag("time.remove.$index").clickable(role = Role.Button) { times.removeAll { it.id == row.id } },
                    )
                }
            }
        }
    }
    if (times.size < 4) {
        BasicText("Add", Modifier.testTag("time.add").clickable(role = Role.Button) { times += ScheduleTimeRow(hour = 12) })
    }
}
```

| SwiftUI | Compose Foundation |
|---|---|
| `VStack(alignment: .leading, spacing: 12)` | `Column(verticalArrangement = Arrangement.spacedBy(12.dp))` |
| `VStack { }` without arguments | centred, 8 apart: write both down |
| `HStack(alignment: .firstTextBaseline)` | `Row` with `alignByBaseline()` on each child; default is `Alignment.CenterVertically`, Compose starts at the top |
| `Spacer()` | `weight(1f)` on the neighbour that may shrink. `Row` measures from left to right, so a long text without weight pushes the rest out |
| `.layoutPriority(1)` | the others get the `weight` |
| `.frame(minHeight: 44)` | `heightIn(min = 44.dp)` and centre the content, SwiftUI does |
| `.frame(maxWidth: .infinity, alignment: .leading)` | `fillMaxWidth()` |
| `.lineLimit(2)` | `maxLines = 2, overflow = TextOverflow.Ellipsis`, the default cuts letters |
| `.fixedSize(horizontal: false, vertical: true)` | nothing, text always gets its height |
| `.minimumScaleFactor(0.7)` | `autoSize = TextAutoSize.StepBased(…)` |
| `.monospacedDigit()` | `Font.monospacedDigit()`: digits of one width, everything between them as it was |
| `.contentShape(Rectangle())` | `clickable` before the padding |
| `struct X: Layout` | `Layout(content) { measurables, constraints -> … }`, the arithmetic carries over |
| `PreferenceKey` | a callback, or state in the parent that children set |
| `.onAppear`, `.onDisappear` | `DisposableEffect(Unit)` with `onDispose`. Both run again when a page comes back |
| `.task`, `.task(id: x)` | `LaunchedEffect(Unit)`, `LaunchedEffect(x)` |
| `.onChange(of: x)` | `OnChange(x)` |
| `.onChange(of: scenePhase)` | `LifecycleResumeEffect(Unit)` |
| `.sensoryFeedback(.success, trigger: x)` | `OnChange(x) { _, _ -> haptics.performHapticFeedback(HapticFeedbackType.Confirm) }`; error is `Reject`, selection `SegmentTick` |
| `AnyLayout` | `if` between `Row` and `Column` |
| `#Preview` | nothing |

### What is there already

`:designsystem` has the parts of SwiftUI the screens call, under their own names, so a line keeps its shape. Import these, not the ones of Compose.

| SwiftUI | `:designsystem` |
|---|---|
| `Text(x).font(…).foregroundStyle(…).lineLimit(…)` | `Text(x, font = …, foregroundStyle = …, lineLimit = …)`, with a role `Text(x, HLTextRole.rowTitle)` |
| `.font`, `.foregroundStyle` on a container | `TextEnvironment(font, foregroundStyle) { … }` |
| `Image(systemName: "bell")`, `Label` | `Image("bell")`, `Label(…)`; a new name needs a line in `port/symbols/map.txt` |
| `Button(action:label:)`, `.buttonStyle` | `Button(action, style = …) { … }` |
| `TextField`, `SecureField`, `Toggle`, `Stepper`, `Picker`, `DatePicker`, `LabeledContent` | the same names; outside a form `Picker` is `MenuPicker` or `SegmentedPicker` |
| `.simultaneousGesture(TapGesture().onEnded { })`, `.scrollDismissesKeyboard(.interactively)` | `Modifier.simultaneousTap { }`, `Modifier.scrollDismissesKeyboard()` |
| `Menu`, `.contextMenu` | `Menu({ Button(…) {}; Divider() }) { label }`, `ContextMenu` |
| `.alert`, `.hlConfirmDestructive` | `Alert`, `HlConfirmDestructive` |
| `ProgressView`, `Divider`, `ViewThatFits`, `@ScaledMetric` | `ProgressView`, `Divider`, `ViewThatFits`, `scaledMetric(…)` |
| `RoundedRectangle(cornerRadius:style: .continuous)`, `Capsule`, `.strokeBorder` | `RoundedRectangle`, `Capsule`, `Modifier.strokeBorder` |
| `NavigationStack(path:)` | `NavigationStack(path, root = { … }) { route -> … }`; the page is `HLNavigationPage(onBack, title = …, actions = …) { … }`, its `dismiss()` is `LocalDismiss.current()` |
| `NavigationLink { page }`, `.hlRowLink { page }` | `LocalNavigationPath.current?.add(PushedPage { … })`; read the store inside the page, not before, or it shows what was there when it was pushed |
| `@State var store` of a page | `rememberPageStore("name") { … }` |
| `ScrollViewReader`, `.id(…)`, `scrollTo` | `ScrollViewProxy(scrollState)`, `Modifier.scrollAnchor(proxy, id)`, `proxy.scrollTo(id, …)` |
| `.textSelection(.enabled)` | `TextSelection { Text(…) }`; anywhere else a text may break behind a hyphen, which Android alone would not do |
| `.textFieldStyle(.roundedBorder)` | `Modifier.testTag(…).hlRoundedBorder()` |
| the undo slot of the shell | `HLUndoToastSlot(action, …)` |
| `ScrollView { VStack { … } }` that is no `HLPage` | `ScrollView { … }`: keeps the bars free inside and the keyboard outside |
| `.interactiveDismissDisabled()` | `InteractiveDismissDisabled()` in the content of the sheet |
| `.refreshable`, `.hlPullToRefresh`, `.hlRefresh(in:)` | `HlPullToRefresh(…) { … }` |
| `Chart` with `.hlChartAxes` | `HLChart(…) { proxy -> … }`, see Charts |

The blocks of iOS 1.8.0 keep their names. These have another form here:

| SwiftUI | `:designsystem` |
|---|---|
| `HLPage(width: .surface)`, `HLPage(columns: .pair)` | the same; `\.hlPageContentWidth` is `LocalHlPageContentWidth` |
| `LazyVGrid(columns: [GridItem(.adaptive(minimum: 76))])` | `LazyVGrid(minimum = 76.dp) { … }`: a short row stays at the leading edge. `HLAdaptiveGrid` centres one of capped tiles |
| `.hlPageColumn(.leading)` in an `HLPageFlow` | `HlPageColumn(HLPageColumnSide.leading) { … }` |
| `HLScoreRing(…).frame(width: 96, height: 96)`, `HLRing` | `HLScoreRing(fraction, side = 96.dp, …)`: a ring is told its side |
| `.hlPushedPageHead("Pulse")` with the actions in its `HLTabHeader` | `HLNavigationPage(onBack, pushedHead = title, actions = …)`, the `HLTabHeader` below without actions |
| `.hlRowActions(delete:edit:share:)`, `.hlSwipeActions`, `.hlSwipeToDismiss` | `HlRowActions(…) { row -> }`, `HlSwipeActions`, `HlSwipeToDismiss`: `row` goes on the element that is read; `\.hlSwipeIsActive` is `LocalHlSwipeIsActive` |
| `HLOnboardingPage { } bar: { }`, `.hlOnboardingTitle()` | `HLOnboardingPage(bar = { … }) { … }`, `HLOnboardingTitle(…)` |
| `.hlChartScrub(…, onPick:)`, `\.hlChartTap`, `HLChartAxis.hours(_:)` | `Modifier.hlChartScrub(…, onPick = …)`, `LocalHlChartTap`, `HLChart(showsHours = true)` |
| `.hlInsetPanel()`, `.hlFieldPlate()` | the same on `Modifier`; what is typed takes `HLTextRole.fieldText` |
| `HLSyncActivityGlyph(now:action:)`, `HLTileSparkline(kind:)` | the caller hands in what they read there: `slotGlyph(now)` of the store, the chart of the metric |

What iOS puts beside a page, for an iPad and an open Duo, becomes what the same line does on an iPhone:

| SwiftUI | Here |
|---|---|
| `HLListDetail(kind:) { list } detail: { … }`, `HLPaneSelection`, `.hlPaneRow`, `.hlHoldsPane` | the list alone, a tap pushes the page |
| `.hlBeside(item:)`, `\.hlCloseBeside`, `HLBesideMenu` | `Sheet(item, onDismiss) { … }` |
| `.hlAnchored(…)`, `.settings(isPresented:content:)` | `Sheet(…)` in the page, the action only sets its state |
| `.hlSubpageTitle("…")` | `title` of `HLNavigationPage` |
| `\.hlIsDetailColumn`, `\.hlFillsColumn`, `HLPageSizeHold`, `.hlDropHint`, `.hlKeepsScrollPlace` | nothing |

Each of them gets its `omitted` line in the file of the screen.

Glass needs something behind it: a page, a sheet and the shell are an `HLGlassScope`, and what scrolls under the bars is inside its `HLGlassContent`. `HLNavigationPage`, `HLSheetScaffold` and the shell do that. Glass without it would be plain grey, and a capture fails. `HLSyncStatusFooter` and `HlPullToRefresh` read `LocalSyncState`, as iOS reads the environment.

A view modifier that wraps its content (`.hlPeriodBar`, `.hlConfirmBar`, `.hlBottomBar`) is a composable with an upper case first letter: `HlPeriodBar(…) { … }`.

## Environment

`@Entry var hlContainerGap` is a `compositionLocalOf` called `LocalHlContainerGap`. `dynamicTypeSize`, `accessibilityReduceMotion` and `accessibilityReduceTransparency` come from `HLEnvironment` in `:designsystem`. "Increase Contrast" is there too: a colour set with four values answers to it by itself. Stores are not looked up by type: the page passes them down, `@Environment(MedicationsStore.self)` becomes a parameter of the screen.

<!-- example: testing/src/test/kotlin/dev/healthlog/android/porting/ViewExample.kt#environment -->
```kotlin
data class HLContainerGap(val before: Dp, val after: Dp) {
    companion object {
        val none = HLContainerGap(before = 0.dp, after = 0.dp)
    }
}

val LocalHlContainerGap = compositionLocalOf { HLContainerGap.none }

/** `.hlContainerGap(_:)` */
@Composable
fun HlContainerGap(spacing: Dp, content: @Composable () -> Unit) =
    CompositionLocalProvider(LocalHlContainerGap provides HLContainerGap(before = spacing, after = spacing), content = content)
```

## Lists and forms

Rows need the identity `ForEach` gives them. In a `Column` that is `key(row.id)`, in a `LazyColumn` `items(rows, key = { it.id })`. A missing key moves typed text and running animations to the neighbour when a row goes. A key used twice, which SwiftUI only logs, stops a `LazyColumn`.

`HLPage` is a scrolling `Column`, not a lazy list: its cards all exist, and a capture shows them all. Use `LazyColumn` only where Swift uses `List` or a lazy stack. A `Form` with its sections is drawn by the form blocks of `:designsystem`.

The keyboard makes a page shorter, it is not padding in what scrolls: Compose scrolls the field someone types into only to where the page can be seen. `HLPage`, `HLNavigationPage` and `HLSheetScaffold` see to it. A list of your own outside them needs `imePadding()` in front of its scrolling.

<!-- example: testing/src/test/kotlin/dev/healthlog/android/porting/ViewExample.kt#for-each -->
```kotlin
@Composable
private fun AddMedicationSheetState.scheduleSection() = HLCard {
    for ((index, row) in times.withIndex()) {
        key(row.id) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                BasicText("Time ${index + 1}: ${row.hour}", Modifier.weight(1f))
                if (times.size > 1) {
                    BasicText(
                        "Remove",
                        Modifier.testTag("time.remove.$index").clickable(role = Role.Button) { times.removeAll { it.id == row.id } },
                    )
                }
            }
        }
    }
    if (times.size < 4) {
        BasicText("Add", Modifier.testTag("time.add").clickable(role = Role.Button) { times += ScheduleTimeRow(hour = 12) })
    }
}
```

## Navigation

A `NavigationPath` is a list of routes for Navigation 3. The value of `navigationDestination(for:)` is the route, `navigationDestination(item:)` becomes one too: push instead of setting the item, pop instead of clearing it.

A covered page leaves the composition. `@State` survives that on iOS, `remember` does not here. Plain values go into `rememberSaveable`, stores a page owns (`@State var store: MedicationDetailStore`) into `rememberPageStore`. Two equal routes would share one page, so a route that can be pushed twice carries its own id. `NavigationStack` in `:designsystem` does all of this and counts the height of a page as part of its identity; the example shows how it works.

<!-- example: testing/src/test/kotlin/dev/healthlog/android/porting/NavigationExample.kt#navigation -->
```kotlin
sealed interface MedicationsRoute {
    data object Root : MedicationsRoute

    /** Pushed twice it has to be two pages, as in a NavigationPath. */
    data class Detail(val id: String, val focus: Focus = Focus.overview, val page: UUID = UUID.randomUUID()) : MedicationsRoute

    enum class Focus { overview, history, compliance }
}

class AppRouter {
    val medsPath = mutableStateListOf<MedicationsRoute>(MedicationsRoute.Root)
}

/** `@State var store: MedicationDetailStore`: lives as long as the page is on the stack. */
class PageModel<Store : Any>(val store: Store) : ViewModel()

@Composable
inline fun <reified Store : Any> rememberPageStore(crossinline create: () -> Store): Store =
    viewModel(key = Store::class.qualifiedName) { PageModel(create()) }.store

@Composable
fun MedicationsStack(router: AppRouter) {
    NavDisplay(
        backStack = router.medsPath,
        onBack = { router.medsPath.removeAt(router.medsPath.lastIndex) },
        entryDecorators = listOf(rememberSaveableStateHolderNavEntryDecorator(), rememberViewModelStoreNavEntryDecorator()),
        entryProvider = entryProvider {
            entry<MedicationsRoute.Root> {
                BasicText("List", Modifier.testTag("list").clickable { router.medsPath += MedicationsRoute.Detail("a") })
            }
            entry<MedicationsRoute.Detail> { route -> MedicationDetail(route, router) }
        },
    )
}

class MedicationDetailStore(val id: String) {
    val instance: UUID = UUID.randomUUID()
}

@Composable
private fun MedicationDetail(route: MedicationsRoute.Detail, router: AppRouter) {
    val store = rememberPageStore { MedicationDetailStore(route.id) }
    var taps by rememberSaveable { mutableIntStateOf(0) }
    Column {
        BasicText("${store.instance} $taps", Modifier.testTag("detail").clickable { taps++ })
        BasicText("Next", Modifier.testTag("next").clickable { router.medsPath += MedicationsRoute.Detail(route.id) })
    }
}
```

An area this app does not have yet is an entry of `WebArea` in `:feature:settings`: its row or tab opens the page of the person's own server in the browser. When the screen comes, its entry goes. No control leads nowhere.

The lock of the app takes every page out of the composition, also while a page waits for another app: thirty seconds in the browser are enough. What asks the phone or the browser and goes on afterwards is therefore registered above the lock, in `RootView`, together with what the page shows of it (`PhoneOnboardingPermissions`), and waits with `front()` before it asks the next question.

Back is the system's gesture. The round button at the top left calls the same `onBack`. A page with unsaved input uses `BackHandler` where iOS uses `hlDiscardGuard`.

## Sheets

`.sheet(item:)` keeps its shape: the caller owns the item and sets it to null when the sheet asks. `HLSheetSize` keeps its cases and names the heights. The sheet is ours, Material's is not used. This is the principle, the building block itself is transferred from `HLSheet.swift` and `HLSheetScaffold.swift`.

<!-- example: testing/src/test/kotlin/dev/healthlog/android/porting/MotionExample.kt#sheet -->
```kotlin
/** [closed] is the position below the lower edge. No size lists it. */
enum class PresentationDetent(val fraction: Float) { closed(0f), medium(0.5f), large(1f) }

enum class HLSheetSize(val detents: List<PresentationDetent>) {
    standard(listOf(PresentationDetent.medium, PresentationDetent.large)),
    compact(listOf(PresentationDetent.medium)),
    form(listOf(PresentationDetent.large)),
}

/**
 * `.sheet(item: $item)` with `.presentationDetents`. The caller keeps the item
 * and sets it to null in [onDismiss]; the sheet never closes on its own account.
 */
@Composable
fun <Item : Any> HLSheet(
    item: Item?,
    size: HLSheetSize,
    onDismiss: () -> Unit,
    topInset: Dp = 0.dp,
    content: @Composable (Item) -> Unit,
) {
    if (item == null) return
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val full = with(LocalDensity.current) { (maxHeight - topInset).toPx() }
        val state = remember(item, full) {
            AnchoredDraggableState(
                initialValue = PresentationDetent.closed,
                anchors = DraggableAnchors {
                    (listOf(PresentationDetent.closed) + size.detents).forEach { it at full * (1 - it.fraction) }
                },
            )
        }
        LaunchedEffect(state) {
            state.animateTo(size.detents.first())
            snapshotFlow { state.settledValue }.filter { it == PresentationDetent.closed }.collect { onDismiss() }
        }
        Column(
            Modifier
                .offset { IntOffset(0, (topInset.toPx() + state.requireOffset()).roundToInt()) }
                .fillMaxWidth()
                .height(maxHeight - topInset)
                .background(Color.White, RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp))
                .anchoredDraggable(state, reverseDirection = false, orientation = Orientation.Vertical)
                .testTag("hl.sheet"),
        ) { content(item) }
    }
}
```

In a screen use what `:designsystem` has: `Sheet(item, onDismiss) { … }` with an `HLSheetScaffold` inside, `HLForm { Section { … } }` for a form in it. `LocalDismiss.current()` is `dismiss()`.

`fullScreenCover` is a sheet of size `Cover`: the whole window, no grabber, no drag. In a sheet a page is pushed with `LocalHlSheetStack.current`. `alert` and `confirmationDialog` go through `hlConfirmDestructive` and its relatives, as on iOS.

## Motion

A SwiftUI spring carries over exactly: stiffness is (2π / response)², the damping ratio is the damping fraction. `Tokens+Motion.kt` has `swiftUISpring`, `swiftUISnappy` and `swiftUISmooth`; the last is a spring, not a curve. Compose names the value that moves instead of wrapping the change: `withAnimation { selection = x }` becomes an `animate…AsState` on what depends on `selection`. Every motion asks `LocalAccessibilityReduceMotion`, as in Swift.

Four things Compose does on its own and iOS does not:

- **A spring stops early and jumps the rest.** It ends once it is nearer than `visibilityThreshold`, 0.01 if nobody says otherwise. That is a third of the way of a card that shrinks to 0.97. Name a threshold of at most 2 % of the way: 0.0005 for a scale, half a pixel for a place, nothing for an opacity.
- **`tween(250)` is no curve of SwiftUI.** Always name the easing: `EaseOut`, `EaseInOut`, `EaseIn`.
- **`AnimatedContent` clips** and grows from the size of what was there. Add `using null` where the new content is larger. A pushed page is not a case for it: the page below has to stay.
- **With animations turned off every animation ends in its first frame,** also the soft fade iOS shows instead, and a spinner. Those few run in `withContext(RunsWithoutMotion)`.

A motion a finger can meet has to stop under it and go on from there with its speed. `MotionTraceTest` steps the clock and shows how to test that; the values it compares with come from SwiftUI, `port/vectors/motion.sh`. Add a curve there with the screen that brings it. What the system draws on iOS and nobody has measured stands in `UnmeasuredMotion` and nowhere else.

`matchedGeometryEffect` inside one container is one element with an animated offset. Between two pages it is `sharedBounds`.

<!-- example: testing/src/test/kotlin/dev/healthlog/android/porting/MotionExample.kt#animation -->
```kotlin
@Composable
fun HLGlassPeriodSegments(options: List<String>, selection: String, onSelection: (String) -> Unit) {
    val reduceMotion = LocalAccessibilityReduceMotion.current
    val haptics = LocalHapticFeedback.current
    BoxWithConstraints(Modifier.testTag("hl.periodBar").selectableGroup().semantics { contentDescription = "Select time range" }) {
        val segment = maxWidth / options.size
        // matchedGeometryEffect(id: "lens"): one lens that moves, instead of two that swap.
        val lens by animateDpAsState(
            targetValue = segment * options.indexOf(selection),
            animationSpec = if (reduceMotion) snap() else swiftUISpring(response = 0.32, dampingFraction = 0.72),
            label = "lens",
        )
        Box(Modifier.offset(x = lens).width(segment).height(44.dp).background(Color.LightGray, CircleShape).testTag("lens"))
        Row {
            for (option in options) {
                Box(
                    Modifier.testTag("segment.$option").width(segment).height(44.dp).selectable(
                        selected = option == selection,
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        role = Role.Tab,
                        onClick = {
                            if (option != selection) haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                            onSelection(option)
                        },
                    ),
                    contentAlignment = Alignment.Center,
                ) { BasicText(option) }
            }
        }
    }
}
```

<!-- example: testing/src/test/kotlin/dev/healthlog/android/porting/MotionExample.kt#transition -->
```kotlin
@Composable
fun ComplianceHistory(isExpanded: Boolean, content: @Composable () -> Unit) {
    val reduceMotion = LocalAccessibilityReduceMotion.current
    AnimatedVisibility(
        visible = isExpanded,
        // .transition(.opacity.combined(with: .move(edge: .top))) under withAnimation(.smooth(duration: 0.25))
        enter = fadeIn(motion(reduceMotion)) + expandVertically(motion(reduceMotion)),
        exit = fadeOut(motion(reduceMotion)) + shrinkVertically(motion(reduceMotion)),
    ) { content() }
}

private fun <T> motion(reduceMotion: Boolean): FiniteAnimationSpec<T> = if (reduceMotion) snap<T>() else swiftUISmooth(duration = 0.25)
```

## Text in several styles

The transferred screens contain no `Text + Text`, they interpolate or place texts side by side. Where one text needs two styles, it is one `AnnotatedString`, so it wraps and is read as one.

<!-- example: testing/src/test/kotlin/dev/healthlog/android/porting/ViewExample.kt#text -->
```kotlin
@Composable
fun HLValueText(value: Double, unit: String, modifier: Modifier = Modifier) {
    val text = buildAnnotatedString {
        withStyle(SpanStyle(fontWeight = FontWeight.Bold, fontSize = 28.sp)) {
            append(HLNumberFormat.decimalMaximumFractionDigits(value, 1))
        }
        append(HLNumberFormat.narrowNoBreakSpace)
        withStyle(SpanStyle(fontSize = 15.sp, color = Color.Gray)) { append(unit) }
    }
    BasicText(text, modifier)
}
```

## Numbers and dates

Everything a person reads goes through `LocaleFormats`: `HLNumberFormat` for numbers, a skeleton for dates (`dMMM`, `jm`), never a pattern such as `dd.MM.`. The language decides more than the separator: Spanish, Italian and Polish write "1234" but "12.345", Mexican Spanish writes "1,234". `java.text` and Android's older `NumberFormat` get that wrong. `IcuFormats` uses ICU's `NumberFormatter`, as iOS does, and is active in the app and in every capture. `port/vectors` holds more than a thousand numbers in eleven languages, computed by the Swift code; `IcuFormatsTest` compares.

The language of a clock is `DeviceLocale.current`, not `Locale.getDefault()`: the phone has its own switch for 24 hours, and iOS puts it into the locale.

A date for the server is `iso8601(instant)`: whole seconds, as `JSONEncoder` writes them. `Instant.toString()` adds the milliseconds.

## Texts, symbols, fonts

- **Texts** come from the iOS string catalogue as Android resources in `:designsystem`. The name of a key: `python3 port/portmap.py string-name "Archive medication?"` prints `t_archive_medication_f9ec`; dotted keys only change the dots, `med.add.title` is `med_add_title`. Screens write `stringResource(R.string.med_add_title)`, `:core` and `:data` write `localized("med.add.title")`. Never type a translation. Where a language of iOS says something wrong, the right words stand under `corrected` in `port/strings-android.json` with the ones they replace; when iOS changes those, `strings.py` stops and the correction is looked at again. A text iOS has dropped while a page here still shows it stands under `leaving`; it goes with the page that reads it last, and `strings.py` says when.
- **Symbols** keep their Apple name in the code, as a key: `systemImage` returns `"bell"`. A table maps the names to Material Symbols Rounded. No shape is traced from an SF Symbol. Where Material Symbols has nothing near, or a symbol carries the recognition of a page, `port/symbols/build.py` draws a plain shape of its own from the idea.
- **Fonts** are Inter for text and Google Sans Flex for rounded figures. Text styles come from `HLTextRole`, sizes in `sp`.

## Identifiers and what is read aloud

`accessibilityIdentifier` becomes `testTag` with the same text. The captures are compared by it, so none may be missing. An element is as large as the point in the chain where the tag stands: before `padding` it includes the padding, after `offset` it has moved along.

| SwiftUI | Compose |
|---|---|
| `.accessibilityElement(children: .combine)` | `semantics(mergeDescendants = true) { }` |
| the same with its own label, or `children: .ignore` | `clearAndSetSemantics { … }` |
| `.accessibilityElement(children: .contain)` | nothing |
| `.accessibilityLabel`, `.accessibilityValue` | `contentDescription`, `stateDescription` |
| `.accessibilityHidden(true)` | `clearAndSetSemantics { }` |
| `.accessibilityAddTraits(.isHeader)` | `heading()` |
| `.accessibilityAddTraits(.isSelected)` | `selected = true`, or `selectable` |
| `.accessibilityActions` | `customActions` |
| `.accessibilityHint` | nothing: TalkBack reads the name of the action, write an `omitted` line |
| `Button`, `Toggle` | `clickable(role = Role.Button)`, `toggleable(role = Role.Switch)` |

<!-- example: testing/src/test/kotlin/dev/healthlog/android/porting/ViewExample.kt#identifiers -->
```kotlin
@Composable
fun ErrorBanner(message: String, errorID: String?, copy: (String) -> Unit) {
    Row(
        // .accessibilityElement(children: .combine) with its own label and value:
        // one element, nothing below it is read.
        Modifier.clearAndSetSemantics {
            testTag = "hl.errorBanner"
            contentDescription = "Error"
            stateDescription = message
            if (errorID != null) {
                customActions = listOf(CustomAccessibilityAction("Copy ID") { copy(errorID); true })
            }
        },
    ) {
        BasicText(message)
        if (errorID != null) BasicText(errorID)
    }
}

@Composable
fun FactRow(label: String, value: String) {
    // .accessibilityElement(children: .combine) alone: the texts below are joined.
    Row(Modifier.testTag("fact.row").semantics(mergeDescendants = true) {}) {
        BasicText(label, Modifier.weight(1f))
        BasicText(value)
    }
}
```

## Reminders

iOS plans with Spezi and AlarmKit, and none of it has a counterpart. Here one function does it all: `DoseReminders.rearm(cause)` rings what is due, withdraws what is settled and sets every alarm of the next two days anew. Whatever could cost an alarm calls it, and nothing else touches `AlarmManager`.

- A store tells the reminders nothing by itself. `LocalReminderFeed` listens to the medications and today's doses and hands them over.
- A notification stands until its dose is answered. `DoseReminderStore.rung` remembers it for as long, and puts it back when a restart or an update emptied the shade.
- An answer counts on this phone in the moment it is stored. Nothing the phone has to know waits for the server: Android ends a receiver after ten seconds.
- Which doses ring stands in `DoseAlarmPlan` in `:core`, without a phone, and is held against values from Swift.
- A new kind of notification gets an entry in `NotificationChannels`. Its sound and urgency are final once it has shipped.
- `ReminderLog` and `LockedReminderStore` lie open before the first unlock. No name, no dose and no id of an account goes in there.
- `tools/emulator/reminders.py` has one case for everything a phone does to an alarm. A new cause gets a new case.

## Charts

Swift Charts has no counterpart. The scale, the reference lines and the rules around them (`MetricChartScale`, `MetricChartMath`) are plain Kotlin and are checked against Swift values. The marks are drawn on one `Canvas`: `LineMark` with `.monotone` is a monotone cubic path, `.linear` a polyline. Axis labels are texts, so they appear in the tree.

What Swift Charts does on its own is measured, not guessed: `port/vectors/charts.sh` runs the chart of the iOS source on a Mac, writes the ticks and domains it chooses to `values/chart-ticks.json` (`ChartTicksVectorTest`), and with a folder as second argument draws the chart to lay beside a capture. Known from there: a grid line without a style is dashed 3 on 3, `.symbol(_:)` on a line is a ring as thick as the line with the line cut away under it, an annotation with `.fit(to: .chart)` may use the room above the plot, and a number axis without a domain begins at zero.

## Tests

- **Transfer the Swift test** with the file, same name, same cases, unless values from the running Swift code cover it (next point). Tests that read source code stay behind. `port/swift-tests.tsv` counts what is open, `port/swift_tests.py --write` renews it.
- **Do not trust the pair.** Code and test can share a misreading. For rules that calculate (doses, scales, formats, decoding) the expected values come from the running Swift code: add rows in `tools/vectors/Sources`, run `tools/vectors/generate.sh`, compare in Kotlin (`CoreVectors.compare`). `port/vectors` does the same for the helpers of `util`. At least one case per rule at an edge: a change of the clock, the last day of a month, zero, nothing.
- **The size of a block** is compared with SwiftUI: `port/vectors/blocks.sh` compiles the Swift blocks alone on a Mac and writes how large each one is, `HLBlockSizesTest` lays out the same here. With a folder as second argument it also draws them, to look at beside a capture. Those pictures hold Apple's font and symbols and never go into the repository.
- **Every flow asks the server for the same things.** `RequestReplayTest` in `:data` runs the flows of `tools/requests` in Kotlin against the answers iOS got and compares method, path, query, headers and body, and what each side read from the answers. A request left out on purpose stands in `port/request-differences.tsv` with its reason and the package that brings it, and nowhere else. A new flow is added on both sides: in `tools/requests/Sources/requests/main.swift`, then `tools/requests/generate.sh`, then in the test. The other tests of `:data` use `TestServer`, a real server on this machine.
- **A dose goes by its slot.** Taken and skipped are sent with `recordFromReminder` or `logIntake`, never by the id of a row: there the server writes over whatever the row holds, also a dose taken on another phone. `DoseSafetyTest` runs every way to a dose against `DoseServer`, which has the server's rules; a new way gets its line in `ways`. A refusal is told, and the list is read again. A correction or a delete by a row hands in what its page shows (`SeenIntake.shown`), never what something else has read since; what the server holds instead is left alone.
- **Capture every screen and state:** a class derived from `ScreenCapture`, one line per capture, the name of the iOS capture. It renders German light, English dark, Korean light and German at 200 % on a screen of 402 x 874 dp (beside the last belongs iOS at accessibility1, not at its largest size), and writes the tree with identifiers, texts, roles, frames and line counts next to each picture.
- **A capture shows no blur.** The renderer of the tests leaves the effect out, an emulator and a phone from Android 12 on draw it. So `ScreenCapture` turns `LocalHLDrawsBlur` off, and a picture shows what Android 9 to 11 show: solid glass and a solid bar. To see the blur look at the pictures of the workflow "Real server".
- **A capture is accepted once somebody has looked at it.** `port/accepted` holds the trees: `python3 port/accepted.py check` names every text that changed and every element that moved by more than a point and a half, `accept` takes the new state over. Do not accept what you have not seen beside iOS.
- **A control that is placed nowhere is not in the tree.** A list keeps a row it has pushed out for a while; Compose marks it as not placed and does not draw it. What is placed stays in the tree, also when it is covered, half scrolled away or disabled.
- **Known and unexplained:** `ShellCapture.sharedFile` in English dark once failed in a full run with "Compose did not get idle", while the page was drawn for the first time. It did not come back in 40 runs of the test alone and in 12 runs of all tests of `:app`, with a load of up to 350 on 24 cores, so a busy machine alone is not it. A capture that hangs now prints what every thread is doing after 50 seconds: look there first.
- **A page the iOS repository has a picture of** is laid beside it: `PictureCapture` draws it with the same data on a screen of the same width, `port/picture.py` measures every line and bar in both.
- **The width of texts** is compared with San Francisco: `port/vectors/texts.sh`, `TextWidthVectorTest`. A picture in docs/screenshots of the iOS repository is 440 points wide, 2.741 pixels to a point.
- **Values from Swift belong to a release.** Every script that writes them calls `portmap.py stamp`. When the reference moves, `check` names the values that were computed from the old source.
- **Every store** gets `assertClearsEverything`.
- **A new library** needs its licence on the page of the settings: `python3 port/licenses.py` writes the list from the version catalogue and the builds, and stops at one whose licence it does not know. CI runs `--check`.

### Is it the same app?

Five checks look at the captures of a run. The first needs somebody who has looked, the second the iPhone, the others only our own trees and the Swift source.

| Check | Fails when | What is meant to be so |
|---|---|---|
| `accepted.py` | a text, a control or a place differs from the capture somebody has looked at | `accept` takes the new state over |
| `treediff.py` | an element is missing, extra, in another order, has other words, another role or state, stands more than 2 dp off or breaks into other lines than on the iPhone, or the app has asked its server for something else | a line with its reason in `port/reference/accepted.tsv` |
| `expected.py` | a text has another size, weight or colour, a button another height, a gap another width than the Swift source says outright | the same list, kind `font`, `color`, `height`, `gap` |
| `probes.py` | a control does nothing when it is touched, has no words for TalkBack, or something composes in every frame of a motion | `port/probes.tsv`, kind `silent`, `nameless`, `restless`, `unseen` |
| `shown.py` | an identifier of a ported view is in no accepted capture: a state nobody has looked at | take the capture, or `port/probes.tsv`, kind `unshown` |

A run of some modules gives the first, the third and the fourth `--partly`: they then say nothing that needs the captures of the others.

`flows.py` names the requests of a transferred repository that no recorded flow sends (kind `unasked`). `wiring.py` runs before the build: a callback with a default that no caller passes, and an `attach…` nobody calls, are controls and results that lead nowhere (`port/probes.tsv`, kind `unwired`).

**The iPhone's side** are the trees in `port/reference`, taken from a recorded sweep of its UI tests; its README describes the form and how a run is taken in. To be compared, a capture of ours has to show the same person at the same moment: `HermeticWorld` in `:testing` gives the answers the iPhone got before its picture was taken, and until there is such a recording those of the iOS fixtures. `SweepCapture` in `:app` walks through that world under the names of the iOS sweep. A page that is new here gets its line there, named as in `QASweepScreenshotsTest`, and then `reference.py import` runs once more. What nobody could answer stands in `probe/unanswered.txt` beside the capture; add the path to `tools/requests/questions.txt` and run `tools/requests/generate.sh <checkout> world`.

**The whole app in one table** is in the summary of every CI run: `python3 port/appmap.py --ios <checkout>` prints it, `--german FILE` writes it in German.

### What CI runs

The repository has 2,000 minutes a month, and each job counts as a full one. In December 2026 two days used them up. So the size of a run is a choice:

| Run | What it does | Minutes |
|---|---|---|
| `gh workflow run CI --ref <branch> -f what=compile`, every push to a draft | the guards, then compiles what the branch touched, with its tests | about 5 |
| `gh workflow run CI --ref <branch>`, every push to a pull request | tests the modules the branch touched and the ones that can feel it (`tools/ci/plan.py`), captures in German light and English dark | 2 to 14, estimated |
| `gh workflow run CI --ref <branch> -f what=everything` | all modules, all four variants, every control touched, lint | about 23 |
| every push to main | the same | about 23 |

A branch compiles until it does, then becomes a pull request, and runs everything once before it is merged. Accept the captures of that run, not of a quick one: only it holds the Korean and the large ones. What needs the iOS source runs in a job of its own, `reference`: a commit the mirror does not have fails there, and the build and the tests run all the same. The guards need no machine at all, `python3 -m unittest discover -s port/tests` and `python3 port/portmap.py --ios <checkout> check` answer in seconds. The caches come from main, so a branch that is behind main compiles more than it has to. The shrunk release is built at night.

A row speaks as the control it is: inside a `Button` nothing merges its own words, the button reads them all. A card with buttons on it takes `containsChildren = true`, which is `.accessibilityElement(children: .contain)`.

## Before a file is done

1. Every declaration of the Swift file is there or has an `omitted` or `inlined` line.
2. The two tables at the top were checked against it.
3. Its tests are transferred, and its rules have values from Swift.
4. Every `accessibilityIdentifier` is a `testTag`.
5. All four captures were looked at, next to iOS, and no state is without one.
6. `portmap.py done`, then `check`.
