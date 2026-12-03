import Foundation

/// A parsed JSON value. The server sends many numbers as strings ("40.82000") and booleans as 0/1,
/// so models read fields through the lenient accessors below instead of strict `Codable` types.
enum JSON: Decodable, Equatable {
    case null
    case bool(Bool)
    case number(Double)
    case string(String)
    case array([JSON])
    case object([String: JSON])

    init(from decoder: Decoder) throws {
        let container = try decoder.singleValueContainer()
        if container.decodeNil() { self = .null }
        else if let value = try? container.decode(Bool.self) { self = .bool(value) }
        else if let value = try? container.decode(Double.self) { self = .number(value) }
        else if let value = try? container.decode(String.self) { self = .string(value) }
        else if let value = try? container.decode([JSON].self) { self = .array(value) }
        else if let value = try? container.decode([String: JSON].self) { self = .object(value) }
        else { throw DecodingError.dataCorruptedError(in: container, debugDescription: "Unsupported JSON value") }
    }

    static func parse(_ data: Data) -> JSON? { try? JSONDecoder().decode(JSON.self, from: data) }

    subscript(key: String) -> JSON {
        if case .object(let fields) = self { return fields[key] ?? .null }
        return .null
    }

    var isNull: Bool { self == .null }
    var exists: Bool { !isNull }

    var object: [String: JSON]? { if case .object(let fields) = self { return fields }; return nil }
    var array: [JSON]? { if case .array(let items) = self { return items }; return nil }
    var items: [JSON] { array ?? [] }

    /// A finite number from a JSON number or a numeric string.
    var double: Double? {
        switch self {
        case .number(let value): return value.isFinite ? value : nil
        case .string(let text):
            guard let value = Double(text.trimmingCharacters(in: .whitespaces)), value.isFinite else { return nil }
            return value
        case .bool(let value): return value ? 1 : 0
        default: return nil
        }
    }

    var int: Int? {
        if case .string(let text) = self, let value = Int(text) { return value }
        guard let value = double, value == value.rounded(), abs(value) < 9e15 else { return nil }
        return Int(value)
    }

    /// Text for strings and numbers ("" for null), the way the web shows a field.
    var string: String {
        switch self {
        case .string(let text): return text
        case .number(let value):
            return value == value.rounded() && abs(value) < 9e15 ? String(Int(value)) : String(value)
        case .bool(let value): return value ? "1" : "0"
        default: return ""
        }
    }

    var optionalString: String? { let text = string; return text.isEmpty ? nil : text }

    /// true, 1, "1" and "true" are true.
    var bool: Bool {
        switch self {
        case .bool(let value): return value
        case .number(let value): return value != 0
        case .string(let text): return text == "1" || text.lowercased() == "true"
        default: return false
        }
    }
}

extension JSON {
    /// Builds a JSON request body from simple values.
    static func body(_ fields: [String: Any?]) -> Data {
        var clean: [String: Any] = [:]
        for (key, value) in fields {
            if let value { clean[key] = value } else { clean[key] = NSNull() }
        }
        return (try? JSONSerialization.data(withJSONObject: clean, options: [.sortedKeys])) ?? Data("{}".utf8)
    }
}
