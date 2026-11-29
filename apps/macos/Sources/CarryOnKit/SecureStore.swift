/*
 * SecureStore.swift — PLAT-002 secure storage for the Carry-On macOS app:
 * the device identity's PRIVATE KEY DER, its certificate DER, and the
 * TrustStore JSON live in the macOS **Keychain** (Security framework, §8.7)
 * when the binary carries a Developer Team ID signature, with a strict
 * owner-only (`0700` dir / `0600` file, atomic rename) local fallback under
 * `~/Library/Application Support/CarryOn/secure/` for ad-hoc signed / local
 * dev builds (where macOS Keychain rejects `kSecAttrAccessible*` with
 * `errSecMissingEntitlement (-34018)` or invalidates ACLs whenever the ad-hoc
 * CDHash changes).
 *
 * Secrets law (EVD-006/§22.3): private keys NEVER go to UserDefaults, logs,
 * Debug descriptions, or evidence bundles. Unparseable/tampered restores fail
 * closed and regenerate a fresh identity (§18.4).
 *
 * Thread-safe (`NSLock`): concurrent startup callers share one serialized
 * load-or-create path so two threads can never mint two different identities.
 */

import Darwin
import Foundation
import Security

public enum SecureStore {

    private static let lock = NSLock()
    private static let service = "com.carryon.identity"
    private static let accountKey = "device-key"
    private static let accountCert = "device-cert"
    private static let accountTrust = "device-trust"

    /// Ad-hoc signed (`codesign --sign -`) or unsigned local binaries have no
    /// stable Apple Team ID: macOS Keychain either returns `-34018`
    /// (`errSecMissingEntitlement`) or ties the item ACL to a single build's
    /// CDHash and prompts/fails across restarts and rebuilds. Detect once at
    /// startup so ad-hoc builds use the owner-only `0600` local store directly,
    /// while properly signed builds use macOS Keychain first.
    private static let isAdHocOrUnsigned: Bool = {
        var selfCode: SecCode?
        guard SecCodeCopySelf(SecCSFlags(), &selfCode) == errSecSuccess,
              let code = selfCode else {
            return true
        }
        var staticCode: SecStaticCode?
        guard SecCodeCopyStaticCode(code, SecCSFlags(), &staticCode) == errSecSuccess,
              let sCode = staticCode else {
            return true
        }
        var infoCF: CFDictionary?
        let status = SecCodeCopySigningInformation(
            sCode,
            SecCSFlags(rawValue: kSecCSSigningInformation),
            &infoCF
        )
        guard status == errSecSuccess, let info = infoCF as? [String: Any] else {
            return true
        }
        if let flagsNum = (info[kSecCodeInfoFlags as String] as? NSNumber)?.uint32Value,
           SecCodeSignatureFlags(rawValue: flagsNum).contains(.adhoc) {
            return true
        }
        guard let teamID = info[kSecCodeInfoTeamIdentifier as String] as? String,
              !teamID.isEmpty else {
            return true
        }
        return false
    }()

    // ---- Keychain primitives (generic password items holding raw bytes) ----

    private static func keychainWrite(_ data: Data, account: String) -> OSStatus {
        let query: [String: Any] = [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrService as String: service,
            kSecAttrAccount as String: account,
        ]
        let attributes: [String: Any] = [
            kSecValueData as String: data,
            kSecAttrAccessible as String: kSecAttrAccessibleWhenUnlockedThisDeviceOnly,
        ]
        var status = SecItemUpdate(query as CFDictionary, attributes as CFDictionary)
        if status == errSecItemNotFound {
            var add = query
            attributes.forEach { add[$0.key] = $0.value }
            status = SecItemAdd(add as CFDictionary, nil)
        } else if status != errSecSuccess {
            // Stale ACL from a prior signature: replace the item cleanly.
            SecItemDelete(query as CFDictionary)
            var add = query
            attributes.forEach { add[$0.key] = $0.value }
            status = SecItemAdd(add as CFDictionary, nil)
        }
        return status
    }

    private static func keychainRead(account: String) -> Data? {
        let query: [String: Any] = [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrService as String: service,
            kSecAttrAccount as String: account,
            kSecReturnData as String: true,
            kSecMatchLimit as String: kSecMatchLimitOne,
        ]
        var out: CFTypeRef?
        let status = SecItemCopyMatching(query as CFDictionary, &out)
        guard status == errSecSuccess else { return nil } // fail closed
        return out as? Data
    }

    private static func keychainDelete(account: String) {
        let query: [String: Any] = [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrService as String: service,
            kSecAttrAccount as String: account,
        ]
        SecItemDelete(query as CFDictionary)
    }

    // ---- Owner-only (0700/0600) local fallback store -----------------------

    private static func secureDirectoryURL() throws -> URL {
        let fm = FileManager.default
        let base: URL
        if let appSupport = fm.urls(for: .applicationSupportDirectory, in: .userDomainMask).first {
            base = appSupport
        } else {
            base = fm.homeDirectoryForCurrentUser
                .appendingPathComponent("Library/Application Support", isDirectory: true)
        }
        let dir = base
            .appendingPathComponent("CarryOn", isDirectory: true)
            .appendingPathComponent("secure", isDirectory: true)
        try fm.createDirectory(
            at: dir,
            withIntermediateDirectories: true,
            attributes: [.posixPermissions: NSNumber(value: Int16(0o700))]
        )
        _ = dir.path.withCString { Darwin.chmod($0, mode_t(0o700)) }
        return dir
    }

    private static func localFileURL(account: String) -> URL? {
        try? secureDirectoryURL().appendingPathComponent("\(account).bin", isDirectory: false)
    }

    private static func localWrite(_ data: Data, account: String) throws {
        let dir = try secureDirectoryURL()
        let target = dir.appendingPathComponent("\(account).bin", isDirectory: false)
        let tmp = dir.appendingPathComponent(".\(account).\(UUID().uuidString).tmp", isDirectory: false)

        let fd = tmp.path.withCString { cPath in
            Darwin.open(cPath, O_WRONLY | O_CREAT | O_TRUNC | O_NOFOLLOW, mode_t(0o600))
        }
        guard fd >= 0 else {
            throw CarryonError(code: -1, message: "Secure store open (\(account)): errno \(errno)")
        }

        var writeErr: Int32 = 0
        data.withUnsafeBytes { raw in
            guard let base = raw.baseAddress else { return }
            var offset = 0
            while offset < raw.count {
                let n = Darwin.write(fd, base.advanced(by: offset), raw.count - offset)
                if n < 0 {
                    if errno == EINTR { continue }
                    writeErr = errno
                    break
                }
                offset += n
            }
        }
        if writeErr == 0 {
            _ = Darwin.fsync(fd)
        }
        _ = Darwin.close(fd)

        if writeErr != 0 {
            try? FileManager.default.removeItem(at: tmp)
            throw CarryonError(code: -1, message: "Secure store write (\(account)): errno \(writeErr)")
        }

        let rc = tmp.path.withCString { src in
            target.path.withCString { dst in
                Darwin.rename(src, dst)
            }
        }
        if rc != 0 {
            let e = errno
            try? FileManager.default.removeItem(at: tmp)
            throw CarryonError(code: -1, message: "Secure store commit (\(account)): errno \(e)")
        }
    }

    private static func localRead(account: String) -> Data? {
        guard let url = localFileURL(account: account),
              FileManager.default.fileExists(atPath: url.path) else {
            return nil
        }
        return try? Data(contentsOf: url)
    }

    private static func localDelete(account: String) {
        guard let url = localFileURL(account: account) else { return }
        try? FileManager.default.removeItem(at: url)
    }

    // ---- Unified storage dispatch (caller holds `lock`) --------------------

    private static func write(_ data: Data, account: String) throws {
        if isAdHocOrUnsigned {
            try localWrite(data, account: account)
            return
        }
        let status = keychainWrite(data, account: account)
        if status == errSecSuccess {
            // Remove any stale fallback file once Keychain succeeds.
            localDelete(account: account)
            return
        }
        // Keychain unavailable (e.g. locked CI keychain or missing entitlement):
        // fall back to owner-only 0600 file storage so credentials persist cleanly.
        do {
            try localWrite(data, account: account)
        } catch {
            throw CarryonError(code: -1, message: "Keychain write (\(account)): OSStatus \(status)")
        }
    }

    private static func read(account: String) -> Data? {
        if isAdHocOrUnsigned {
            if let data = localRead(account: account) {
                return data
            }
            // One-time migration if an earlier launch managed to store in Keychain.
            if let migrated = keychainRead(account: account) {
                try? localWrite(migrated, account: account)
                return migrated
            }
            return nil
        }
        if let data = keychainRead(account: account) {
            return data
        }
        return localRead(account: account)
    }

    private static func delete(account: String) {
        if !isAdHocOrUnsigned {
            keychainDelete(account: account)
        }
        localDelete(account: account)
    }

    // ---- the durable device identity ---------------------------------------

    /// The durable identity: restore from persisted DERs (stable pin across
    /// launches, §18.4) or generate + persist a fresh one. The key DER exists
    /// in memory only inside the engine after this returns.
    public static func loadOrCreateIdentity(name: String) throws -> DeviceIdentity {
        lock.lock()
        defer { lock.unlock() }

        if let cert = read(account: accountCert), let key = read(account: accountKey) {
            if let id = try? DeviceIdentity.fromDER(name: name, cert: cert, key: key) {
                return id
            }
            // Unparseable/tampered restore fails closed: drop + regenerate.
            delete(account: accountCert)
            delete(account: accountKey)
        }
        let id = try DeviceIdentity.generate(name: name)
        // The ONLY two lines that ever touch the SECRET; straight to secure storage.
        try write(try id.keyDER(), account: accountKey)
        try write(try id.certDER(), account: accountCert)
        return id
    }

    // ---- the trust store (pins only) ---------------------------------------

    public static func saveTrust(json: String) throws {
        lock.lock()
        defer { lock.unlock() }
        try write(Data(json.utf8), account: accountTrust)
    }

    public static func loadTrust() -> TrustStore? {
        lock.lock()
        defer { lock.unlock() }
        guard let data = read(account: accountTrust),
              let json = String(data: data, encoding: .utf8),
              let trust = try? TrustStore.fromJSON(json) else { return nil }
        return trust
    }
}
