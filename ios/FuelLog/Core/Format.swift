import Foundation

/// Display formatting in the app language's locale.
enum Fmt {
    static func number(_ value: Double?, digits: Int = 2, minDigits: Int = 0) -> String {
        guard let value, value.isFinite else { return "—" }
        let formatter = NumberFormatter()
        formatter.locale = AppLanguage.locale
        formatter.numberStyle = .decimal
        formatter.minimumFractionDigits = minDigits
        formatter.maximumFractionDigits = digits
        return formatter.string(from: NSNumber(value: value)) ?? String(value)
    }

    static func with(_ value: Double?, _ unit: String, digits: Int = 2, minDigits: Int = 0) -> String {
        guard let value, value.isFinite else { return "—" }
        return unit.isEmpty ? number(value, digits: digits, minDigits: minDigits) : number(value, digits: digits, minDigits: minDigits) + " " + unit
    }

    static func money(_ value: Double?, _ currency: String) -> String { with(value, currency, digits: 2, minDigits: 2) }

    /// A number for an editable text field (no grouping), using the locale's decimal separator.
    static func field(_ value: Double?, digits: Int = 3) -> String {
        guard let value, value.isFinite else { return "" }
        let formatter = NumberFormatter()
        formatter.locale = AppLanguage.locale
        formatter.numberStyle = .decimal
        formatter.usesGroupingSeparator = false
        formatter.maximumFractionDigits = digits
        return formatter.string(from: NSNumber(value: value)) ?? apiNumber(value)
    }

    static func date(_ day: String, style: DateFormatter.Style = .medium) -> String {
        guard let date = Day.local(day) else { return day }
        let formatter = DateFormatter()
        formatter.locale = AppLanguage.locale
        formatter.dateStyle = style
        formatter.timeStyle = .none
        return formatter.string(from: date)
    }

    /// "March 2026" for "2026-03".
    static func month(_ month: String) -> String {
        guard let date = Day.local(month + "-01") else { return month }
        let formatter = DateFormatter()
        formatter.locale = AppLanguage.locale
        formatter.setLocalizedDateFormatFromTemplate("LLLL yyyy")
        return formatter.string(from: date).capitalized(with: AppLanguage.locale)
    }

    /// "Mar" for "2026-03".
    static func shortMonth(_ month: String) -> String {
        guard let date = Day.local(month + "-01") else { return month }
        let formatter = DateFormatter()
        formatter.locale = AppLanguage.locale
        formatter.setLocalizedDateFormatFromTemplate("LLL")
        return formatter.string(from: date)
    }

    static func days(_ value: Double?) -> String {
        guard let value, value.isFinite else { return "—" }
        let rounded = (value * 10).rounded() / 10
        return rounded == 1 ? L("1 day") : L("%@ days", number(rounded, digits: 1))
    }

    /// "in 12 days", "today", "5 days ago".
    static func relative(_ day: String) -> String {
        guard let days = Day.days(from: Day.today(), to: day) else { return day }
        let n = Int(days.rounded())
        if n == 0 { return L("Today") }
        if n == -1 { return L("Yesterday") }
        if n < 0 { return L("%d days ago", -n) }
        return L("in %d days", n)
    }
}
