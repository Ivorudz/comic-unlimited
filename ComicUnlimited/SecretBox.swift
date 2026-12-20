import CryptoKit
import Foundation
import Security

/// Contraseñas y sesiones guardadas en la caja fuerte del iPhone (el llavero), solo en este dispositivo.
/// Si el llavero no anda (puede pasar dentro de LiveContainer), van a un archivo protegido de la app
/// que no entra en las copias de seguridad. Nunca en los ajustes comunes (UserDefaults), que no van cifrados.
enum SecretBox {
    // MARK: Leer y guardar

    static func data(service: String, account: String) -> Data? {
        var query = baseQuery(service, account)
        query[kSecReturnData as String] = true
        query[kSecMatchLimit as String] = kSecMatchLimitOne
        var result: AnyObject?
        if SecItemCopyMatching(query as CFDictionary, &result) == errSecSuccess, let data = result as? Data {
            return data
        }
        return try? Data(contentsOf: fallbackFile(service, account))
    }

    static func string(service: String, account: String) -> String? {
        data(service: service, account: account).flatMap { String(data: $0, encoding: .utf8) }
    }

    /// Guarda el valor (o lo borra si es nil o vacío).
    static func set(_ value: Data?, service: String, account: String) {
        SecItemDelete(baseQuery(service, account) as CFDictionary)
        let file = fallbackFile(service, account)
        guard let value, !value.isEmpty else {
            try? FileManager.default.removeItem(at: file)
            return
        }
        var item = baseQuery(service, account)
        item[kSecValueData as String] = value
        item[kSecAttrAccessible as String] = kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly
        if SecItemAdd(item as CFDictionary, nil) == errSecSuccess {
            try? FileManager.default.removeItem(at: file)
        } else {
            writeFallback(value, to: file)
        }
    }

    static func setString(_ value: String?, service: String, account: String) {
        set(value.map { Data($0.utf8) }, service: service, account: account)
    }

    // MARK: Pasar lo viejo a la caja fuerte

    /// Lo que versiones anteriores guardaban en los ajustes comunes pasa a la caja fuerte (una sola vez, al abrir la app).
    static func migrateOldSettings() {
        move("metron.password", service: MetronAccount.service, account: "password")
        move("community.session", service: Community.secretService, account: "session")
        move("marvel.password.fallback", service: "ComicUnlimited.marvel", account: "password")
        move("marvel.session.fallback", service: "ComicUnlimited.marvel", account: "session-cookies")
    }

    private static func move(_ key: String, service: String, account: String) {
        let defaults = UserDefaults.standard
        guard let old = defaults.object(forKey: key) else { return }
        // Si ya hay algo en la caja fuerte, gana eso (es lo más nuevo).
        if data(service: service, account: account) == nil {
            if let text = old as? String { setString(text, service: service, account: account) }
            if let blob = old as? Data { set(blob, service: service, account: account) }
        }
        defaults.removeObject(forKey: key)
    }

    // MARK: Por dentro

    private static func baseQuery(_ service: String, _ account: String) -> [String: Any] {
        [kSecClass as String: kSecClassGenericPassword,
         kSecAttrService as String: service,
         kSecAttrAccount as String: account]
    }

    private static func fallbackFile(_ service: String, _ account: String) -> URL {
        let base = FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask)[0]
            .appendingPathComponent("Secretos", isDirectory: true)
        let name = SHA256.hash(data: Data("\(service)|\(account)".utf8)).map { String(format: "%02x", $0) }.joined()
        return base.appendingPathComponent(name)
    }

    private static func writeFallback(_ value: Data, to file: URL) {
        var folder = file.deletingLastPathComponent()
        try? FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
        // Fuera de las copias de seguridad (iCloud o la compu).
        var values = URLResourceValues()
        values.isExcludedFromBackup = true
        try? folder.setResourceValues(values)
        try? value.write(to: file, options: [.atomic, .completeFileProtectionUntilFirstUserAuthentication])
    }
}
