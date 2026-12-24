import AVFoundation
import PhotosUI
import RJPCore
import SwiftUI

/// Take a photo, or choose one. Choosing needs no permission: the system only hands over that one photo.
struct PhotoButtons: View {
    let onPhoto: (Data) -> Void

    @Environment(\.openURL) private var openURL
    @State private var camera = false
    @State private var denied = false
    @State private var failed = false
    @State private var choosing = false
    @State private var chosen: PhotosPickerItem?

    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            Flow {
                if UIImagePickerController.isSourceTypeAvailable(.camera) { Button(t("identify_take")) { take() }.buttonStyle(.line) }
                Button(t("identify_choose")) { choosing = true }.buttonStyle(.line).accessibilityIdentifier("choose-photo")
            }
            if failed { Text(t("identify_error")).announced() }
        }
        .photosPicker(isPresented: $choosing, selection: $chosen, matching: .images)
        .onChange(of: chosen) { _, item in
            guard let item else { return }
            chosen = nil
            Task {
                let data = try? await item.loadTransferable(type: Data.self)
                failed = data == nil
                if let data { onPhoto(data) }
            }
        }
        .fullScreenCover(isPresented: $camera) {
            Camera { image in
                camera = false
                guard let image else { return }
                Task {
                    // The JPEG keeps which way the phone was held; whoever reads it turns the photo upright.
                    let data = await Self.jpeg(image)
                    failed = data == nil
                    if let data { onPhoto(data) }
                }
            }
            .ignoresSafeArea()
        }
        .alert(t("camera_denied"), isPresented: $denied) {
            Button(t("camera_settings")) { if let url = URL(string: UIApplication.openSettingsURLString) { openURL(url) } }
            Button(t("plants_cancel"), role: .cancel) {}
        }
    }

    private func take() {
        Task {
            if await AVCaptureDevice.requestAccess(for: .video) { camera = true } else { denied = true }
        }
    }

    @concurrent private nonisolated static func jpeg(_ image: UIImage) async -> Data? { image.jpegData(compressionQuality: 0.95) }
}

/// The system's own camera screen. The photo is not saved anywhere.
private struct Camera: UIViewControllerRepresentable {
    let done: (UIImage?) -> Void

    func makeUIViewController(context: Context) -> UIImagePickerController {
        let picker = UIImagePickerController()
        picker.sourceType = .camera
        picker.delegate = context.coordinator
        return picker
    }

    func updateUIViewController(_ picker: UIImagePickerController, context: Context) {}
    func makeCoordinator() -> Coordinator { Coordinator(done) }

    final class Coordinator: NSObject, UIImagePickerControllerDelegate, UINavigationControllerDelegate {
        let done: (UIImage?) -> Void
        init(_ done: @escaping (UIImage?) -> Void) { self.done = done }

        func imagePickerController(_ picker: UIImagePickerController, didFinishPickingMediaWithInfo info: [UIImagePickerController.InfoKey: Any]) {
            done(info[.originalImage] as? UIImage)
        }
        func imagePickerControllerDidCancel(_ picker: UIImagePickerController) { done(nil) }
    }
}
