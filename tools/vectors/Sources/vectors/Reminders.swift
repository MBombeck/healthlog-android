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
                    "accountSlot": MedicationReminderSlot.accountSlot(deliveredAt: at, deviceTimeZone: zone(device), accountTimeZone: zone(account)),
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
                alarms.append([
                    "plan": name, "medication": text, "device": device, "account": account, "now": now, "slot": slots[0].scheduledAt,
                    "reminds": MedicationReminderDeliveryPolicy.plansLocalReminder(for: medication),
                    "rings": rings(medication, now: now, device: zone(device), account: zone(account), settled: slots),
                ])
            }
        }
    }
    return [("bookings", bookings), ("resolved", resolved), ("alarms", alarms)]
}

/// The doses of the next 48 hours by the iOS engine, and the next one in any case.
private func rings(
    _ medication: Medication, now: Date, device: TimeZone, account: TimeZone, settled: [MedicationReminderCompletion.ResolvedSlot]
) -> [Date] {
    guard MedicationReminderDeliveryPolicy.plansLocalReminder(for: medication) else { return [] }
    let context = MedicationRecurrenceEngine.Context(medication: medication, timeZone: device, now: now)
    let end = now.addingTimeInterval(48 * 3600)
    var found: [Date] = []
    for entry in medication.schedule.entries {
        var after = now, own: [Date] = []
        for _ in 0 ..< 400 {
            guard let next = MedicationRecurrenceEngine.nextOccurrence(after: after, entry: entry, context: context)?.at, next <= end || own.isEmpty else { break }
            if !MedicationReminderCompletion.occurrenceIsResolved(
                medicationId: medication.id, start: next, slots: settled, deviceTimeZone: device, accountTimeZone: account
            ) { own.append(next) }
            after = next
        }
        found += own
    }
    return found.sorted()
}
