import AppKit
import Foundation

/// One native application alert in a separate process mode; no Nearby or Bluetooth manager is created.
enum HuddleSystemAlertMode {
    private struct Request: Decodable {
        let title: String
        let message: String
        let primaryLabel: String
        let secondaryLabel: String

        enum CodingKeys: String, CodingKey {
            case title, message
            case primaryLabel = "primary_label"
            case secondaryLabel = "secondary_label"
        }
    }

    static func run() -> Int32 {
        var input = Data()
        while true {
            let chunk = FileHandle.standardInput.readData(ofLength: 1024)
            if chunk.isEmpty { break }
            input.append(chunk)
            guard input.count <= 8192 else { return 2 }
        }
        guard let request = try? JSONDecoder().decode(Request.self, from: input),
              !request.title.isEmpty, request.title.utf8.count <= 512,
              request.message.utf8.count <= 4096,
              !request.primaryLabel.isEmpty, request.primaryLabel.utf8.count <= 128,
              !request.secondaryLabel.isEmpty, request.secondaryLabel.utf8.count <= 128 else { return 2 }

        let application = NSApplication.shared
        application.setActivationPolicy(.accessory)
        application.appearance = NSAppearance(named: .darkAqua)
        let alert = NSAlert()
        alert.alertStyle = .informational
        alert.messageText = request.title
        alert.informativeText = request.message
        if let path = Bundle.main.path(forResource: "Huddle", ofType: "icns"), let image = NSImage(contentsOfFile: path) {
            alert.icon = image
            application.applicationIconImage = image
        }
        alert.addButton(withTitle: request.primaryLabel)
        alert.addButton(withTitle: request.secondaryLabel)
        application.activate(ignoringOtherApps: true)
        let result = alert.runModal() == .alertFirstButtonReturn ? "primary" : "secondary"
        guard let data = try? JSONSerialization.data(withJSONObject: ["action": result]) else { return 2 }
        FileHandle.standardOutput.write(data)
        FileHandle.standardOutput.write(Data([0x0A]))
        return 0
    }
}
