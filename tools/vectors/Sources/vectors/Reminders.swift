import Foundation
@testable import HealthLogCore

/// At home, two hours off, far away, and across the date line.
private let zones: [(device: String, account: String)] = [
    ("Europe/Berlin", "Europe/Berlin"), ("Europe/London", "Europe/Berlin"), ("America/New_York", "Europe/Berlin"),
    ("Asia/Bangkok", "Europe/Berlin"), ("Europe/Berlin", "Asia/Seoul"), ("Pacific/Auckland", "America/Los_Angeles"), ("Asia/Kolkata", "UTC"),
]

/// Both nights on which the clocks of Berlin change, and an ordinary one.
private let nights = ["2026-03-29", "2026-10-25", "2026-06-10"]

func reminderRows() -> [(String, [Row])] {
    var bookings: [Row] = [], resolved: [Row] = [], alarms: [Row] = []
    for (device, account) in zones {
        for night in nights {
            let day = CalendarDate.localDay(night, calendar: calendar(device))!
            for minutes in stride(from: -300, through: 1500, by: 75) {
                let at = day.addingTimeInterval(Double(minutes) * 60)
                let booking = MedicationReminderSlot.booking(deliveredAt: at, deviceTimeZone: zone(device), accountTimeZone: zone(account))
                bookings.append([
                    "device": device, "account": account, "at": at,
                    "scheduledFor": booking.scheduledFor, "pin": booking.pin,
                    "takenAt": booking.takenAt(now: at.addingTimeInterval(90 * 60)), "takenEarly": booking.takenAt(now: at.addingTimeInterval(-90 * 60)),
                    "rings": MedicationReminderClock(account: zone(account), device: zone(device)).rings(for: at),
                ])
                for offset in [-360, -5, 0, 4, 6, 60, 360] {
                    let slot = MedicationReminderCompletion.ResolvedSlot(medicationId: "m1", scheduledAt: at.addingTimeInterval(Double(offset) * 60))
                    resolved.append([
                        "device": device, "account": account, "at": at, "slot": slot.scheduledAt,
                        "resolved": MedicationReminderCompletion.occurrenceIsResolved(
                            medicationId: "m1", start: at, slots: [slot], deviceTimeZone: zone(device), accountTimeZone: zone(account)
                        ),
                    ])
                }
            }
        }
    }

    let times: Row = ["windowStart": "08:00", "windowEnd": "09:00", "scheduleType": "SCHEDULED"]
    func plan(_ fields: Row, _ more: Row = [:]) -> Row {
        (["schedules": [times.merging(fields) { $1 }]] as Row).merging(more) { $1 }
    }
    let plans: [(String, Row)] = [
        ("three a day", plan(["rrule": "FREQ=DAILY", "timesOfDay": ["02:30", "08:00", "20:00"]])),
        ("weekly", plan(["rrule": "FREQ=WEEKLY;BYDAY=SA", "timesOfDay": ["09:00"]])),
        ("every 2 weeks", plan(["rrule": "FREQ=WEEKLY;INTERVAL=2;BYDAY=SU"], ["startsOn": "2026-01-04"])),
        ("monthly 31", plan(["rrule": "FREQ=MONTHLY;BYMONTHDAY=31"])),
        ("rolling", plan(["rollingIntervalDays": 2], ["lastTakenAt": "2026-03-27T21:00:00Z"])),
        ("as needed", plan(["scheduleType": "PRN"])),
        ("reminders off", plan(["rrule": "FREQ=DAILY"], ["notificationsEnabled": false])),
        ("the server says no", plan(["rrule": "FREQ=DAILY"], ["remindersActive": false])),
        ("on record only", plan(["rrule": "FREQ=DAILY"], ["trackIntake": false])),
        ("archived", plan(["rrule": "FREQ=DAILY"], ["active": false])),
        ("ends that night", plan(["rrule": "FREQ=DAILY", "timesOfDay": ["01:00", "21:00"]], ["startsOn": "2026-01-14", "endsOn": "2026-03-29"])),
    ]
    for (device, account) in zones {
        for night in nights {
            let now = CalendarDate.localDay(night, calendar: calendar(device))!.addingTimeInterval(-3 * 3600)
            for (name, fields) in plans {
                let (text, medication) = medication(fields)
                // Settled: what the account's own zone has at eight on that day.
                let slots = [MedicationReminderCompletion.ResolvedSlot(
                    medicationId: "m1",
                    scheduledAt: calendar(account).date(bySettingHour: 8, minute: 0, second: 0, of: CalendarDate.localDay(night, calendar: calendar(account))!)!
                )]
                // Living there, and landed there from the zone of the account an hour before.
                for landed in device == account ? [false] : [false, true] {
                    let travels = landed ? [MedicationReminderClock.Travel(at: now.addingTimeInterval(-3600), from: zone(account))] : []
                    let clock = MedicationReminderClock(account: zone(account), device: zone(device), travels: travels)
                    let doses = doses(medication, now: now, clock: clock, settled: slots)
                    alarms.append([
                        "plan": name, "medication": text, "device": device, "account": account, "now": now, "slot": slots[0].scheduledAt,
                        "landed": travels.first?.at,
                        "reminds": MedicationReminderDeliveryPolicy.plansLocalReminder(for: medication),
                        "rings": doses.map(\.rings), "slots": doses.map(\.slot),
                    ])
                }
            }
        }
    }
    return [("bookings", bookings), ("resolved", resolved), ("alarms", alarms)]
}

/// The doses of the next 48 hours by the iOS engine, and the next one in any case.
private func doses(
    _ medication: Medication, now: Date, clock: MedicationReminderClock, settled: [MedicationReminderCompletion.ResolvedSlot]
) -> [MedicationReminderClock.Dose] {
    guard MedicationReminderDeliveryPolicy.plansLocalReminder(for: medication) else { return [] }
    let context = MedicationRecurrenceEngine.Context(medication: medication, timeZone: clock.account, now: now)
    let end = now.addingTimeInterval(48 * 3600)
    var found: [MedicationReminderClock.Dose] = []
    for entry in medication.schedule.entries {
        var after = now, own: [MedicationReminderClock.Dose] = []
        for _ in 0 ..< 400 {
            guard let next = clock.nextDose(after: after, entry: entry, context: context, now: now), next.rings <= end || own.isEmpty else { break }
            if !MedicationReminderCompletion.occurrenceIsResolved(
                medicationId: medication.id, start: next.rings, plannedSlot: next.slot, slots: settled,
                deviceTimeZone: clock.device, accountTimeZone: clock.account
            ) { own.append(next) }
            after = next.rings
        }
        found += own
    }
    return found.sorted { $0.rings < $1.rings }
}
