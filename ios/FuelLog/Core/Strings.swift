import Foundation

/// The app's interface language (System, English or Polski), separate from the account language
/// that the server uses for the website and downloads.
enum AppLanguage {
    static let key = "appLanguage"

    static var choice: String { UserDefaults.standard.string(forKey: key) ?? "system" }

    static var isPolish: Bool {
        switch choice {
        case "pl": return true
        case "en": return false
        default: return Locale.preferredLanguages.first?.hasPrefix("pl") == true
        }
    }

    static var locale: Locale { Locale(identifier: isPolish ? "pl_PL" : (choice == "en" ? "en_US" : Locale.current.identifier)) }
}

/// Translates an English interface string. The app's own strings come first, then the translations
/// shared with the web and desktop apps (which include the server's error messages).
func L(_ text: String) -> String {
    guard AppLanguage.isPolish else { return text }
    if let value = appPolish[text] ?? sharedPolish[text] { return value }
    for (prefix, polish) in [("Server returned HTTP", "Serwer zwrócił HTTP"), ("Could not reach the server: ", "Nie można połączyć się z serwerem: ")]
    where text.hasPrefix(prefix) {
        return polish + text.dropFirst(prefix.count)
    }
    return text
}

/// L() with String(format:) arguments.
func L(_ text: String, _ arguments: CVarArg...) -> String {
    String(format: L(text), locale: AppLanguage.locale, arguments: arguments)
}
