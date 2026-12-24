import SwiftUI
import VisionKit

/// Reads the QR code with a plant code off the screen of another device. `done` gets nil when the user goes back.
struct CodeScanner: View {
    static var works: Bool { DataScannerViewController.isSupported }

    let done: (String?) -> Void
    @Environment(\.openURL) private var openURL

    var body: some View {
        ZStack(alignment: .bottom) {
            if DataScannerViewController.isAvailable { Scanner(found: done).ignoresSafeArea() } else {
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
        let found: (String?) -> Void

        func makeUIViewController(context: Context) -> DataScannerViewController {
            let scanner = DataScannerViewController(recognizedDataTypes: [.barcode(symbologies: [.qr])], isHighlightingEnabled: true)
            scanner.delegate = context.coordinator
            return scanner
        }
        func updateUIViewController(_ scanner: DataScannerViewController, context: Context) { try? scanner.startScanning() }
        static func dismantleUIViewController(_ scanner: DataScannerViewController, coordinator: Coordinator) { scanner.stopScanning() }
        func makeCoordinator() -> Coordinator { Coordinator(found) }

        final class Coordinator: NSObject, DataScannerViewControllerDelegate {
            private var found: ((String?) -> Void)?
            init(_ found: @escaping (String?) -> Void) { self.found = found }

            func dataScanner(_ scanner: DataScannerViewController, didAdd items: [RecognizedItem], allItems: [RecognizedItem]) {
                for case .barcode(let code) in items {
                    // Only a plant code, and not whatever else is in view.
                    guard let text = code.payloadStringValue, text.hasPrefix("https://redjeplant.nl/sync#") else { continue }
                    found?(text)
                    found = nil
                    return
                }
            }
        }
    }
}
