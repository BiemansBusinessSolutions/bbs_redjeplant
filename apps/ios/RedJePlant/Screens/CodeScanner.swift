import SwiftUI
import VisionKit

/// Reads the QR code off the screen of another device: a plant code, or the key of a new device. `done` gets nil when the user goes back.
struct CodeScanner: View {
    static var works: Bool { DataScannerViewController.isSupported }

    /// Whether this is a code that can be used here; it goes on looking until there is one.
    let wanted: (String) -> Bool
    let done: (String?) -> Void
    @Environment(\.openURL) private var openURL

    var body: some View {
        ZStack(alignment: .bottom) {
            if DataScannerViewController.isAvailable { Scanner(wanted: wanted, found: done).ignoresSafeArea() } else {
                VStack(spacing: 14) {
                    Text(t("camera_denied")).multilineTextAlignment(.center)
                    Button(t("camera_settings")) { if let url = URL(string: UIApplication.openSettingsURLString) { openURL(url) } }.buttonStyle(.main)
                }
                .padding(gutter).frame(maxWidth: .infinity, maxHeight: .infinity).background(Rjp.ground.ignoresSafeArea())
            }
            Button(t("sync_cancel")) { done(nil) }.buttonStyle(.main).padding(.bottom, 24)
        }
    }

    private struct Scanner: UIViewControllerRepresentable {
        let wanted: (String) -> Bool
        let found: (String?) -> Void

        func makeUIViewController(context: Context) -> DataScannerViewController {
            let scanner = DataScannerViewController(recognizedDataTypes: [.barcode(symbologies: [.qr])], isHighlightingEnabled: true)
            scanner.delegate = context.coordinator
            return scanner
        }
        func updateUIViewController(_ scanner: DataScannerViewController, context: Context) { try? scanner.startScanning() }
        static func dismantleUIViewController(_ scanner: DataScannerViewController, coordinator: Coordinator) { scanner.stopScanning() }
        func makeCoordinator() -> Coordinator { Coordinator(wanted, found) }

        final class Coordinator: NSObject, DataScannerViewControllerDelegate {
            private let wanted: (String) -> Bool
            private var found: ((String?) -> Void)?
            init(_ wanted: @escaping (String) -> Bool, _ found: @escaping (String?) -> Void) { (self.wanted, self.found) = (wanted, found) }

            func dataScanner(_ scanner: DataScannerViewController, didAdd items: [RecognizedItem], allItems: [RecognizedItem]) {
                for case .barcode(let code) in items {
                    guard let text = code.payloadStringValue, wanted(text) else { continue }
                    found?(text)
                    found = nil
                    return
                }
            }
        }
    }
}
