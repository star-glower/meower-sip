import AVFoundation
import MeowerCore
import SwiftUI
import VisionKit

/// Reads the setup code from the FreePBX page, with the camera or as a pasted link.
struct ScanView: View {
    @Environment(AppModel.self) private var model
    @Environment(\.appLanguage) private var lang
    @Environment(\.dismiss) private var dismiss
    @Environment(\.openURL) private var openURL

    /// nil until the person has answered the camera question.
    @State private var mayUseCamera: Bool?
    @State private var isWrongCode = false

    var body: some View {
        NavigationStack {
            Group {
                if mayUseCamera == true {
                    CodeScanner(found: read)
                        .ignoresSafeArea()
                } else if mayUseCamera == false {
                    ContentUnavailableView {
                        Label(lang("setup.scan"), systemImage: "qrcode.viewfinder")
                    } description: {
                        Text(lang("scan.camera"))
                    } actions: {
                        Button(lang("alert.openSettings")) {
                            if let settings = URL(string: UIApplication.openSettingsURLString) { openURL(settings) }
                        }
                    }
                } else {
                    Color.clear
                }
            }
            .frame(maxWidth: .infinity, maxHeight: .infinity)
            .safeAreaInset(edge: .bottom) { hint }
            .navigationTitle(lang("setup.scan"))
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button(lang("common.cancel")) { dismiss() }
                }
                ToolbarItem(placement: .topBarTrailing) {
                    PasteButton(payloadType: String.self) { strings in
                        Task { @MainActor in read(strings.joined()) }
                    }
                    .labelStyle(.iconOnly)
                    .buttonBorderShape(.circle)
                }
                .sharedBackgroundVisibility(.hidden)
            }
        }
        .task {
            guard DataScannerViewController.isSupported else {
                mayUseCamera = false
                return
            }
            mayUseCamera = await AVCaptureDevice.requestAccess(for: .video)
        }
    }

    private var hint: some View {
        Text(isWrongCode ? lang("scan.invalid") : lang("scan.hint"))
            .font(.subheadline)
            .multilineTextAlignment(.center)
            .padding(.horizontal, 20)
            .padding(.vertical, 14)
            .glassEffect(.regular, in: .rect(cornerRadius: 22))
            .frame(maxWidth: 440)
            .padding(20)
    }

    private func read(_ text: String) {
        guard let link = SetupLink(text) else {
            isWrongCode = true
            return
        }
        dismiss()
        // One sheet has to be gone before the next can appear.
        Task {
            try? await Task.sleep(for: .milliseconds(500))
            model.setupLink = link
        }
    }
}

private struct CodeScanner: UIViewControllerRepresentable {
    let found: @MainActor (String) -> Void

    func makeCoordinator() -> Coordinator { Coordinator(found: found) }

    func makeUIViewController(context: Context) -> DataScannerViewController {
        let scanner = DataScannerViewController(
            recognizedDataTypes: [.barcode(symbologies: [.qr])], isHighlightingEnabled: true
        )
        scanner.delegate = context.coordinator
        return scanner
    }

    func updateUIViewController(_ scanner: DataScannerViewController, context: Context) {
        if !scanner.isScanning { try? scanner.startScanning() }
    }

    static func dismantleUIViewController(_ scanner: DataScannerViewController, coordinator: Coordinator) {
        scanner.stopScanning()
    }

    @MainActor
    final class Coordinator: NSObject, DataScannerViewControllerDelegate {
        private let found: @MainActor (String) -> Void
        private var isDone = false

        init(found: @escaping @MainActor (String) -> Void) {
            self.found = found
        }

        func dataScanner(
            _ dataScanner: DataScannerViewController, didAdd addedItems: [RecognizedItem], allItems: [RecognizedItem]
        ) {
            for case .barcode(let code) in addedItems {
                guard !isDone, let text = code.payloadStringValue else { continue }
                isDone = SetupLink(text) != nil
                found(text)
            }
        }
    }
}
