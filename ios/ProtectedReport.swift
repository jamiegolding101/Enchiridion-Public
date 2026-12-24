import SwiftUI
import PDFKit
import CoreText
import CoreTransferable
import UniformTypeIdentifiers

// Share only the checked, locked PDF. The share sheet receives no plain-text alternative.
struct ProtectedReport: Transferable {
    let bytes: Data

    static var transferRepresentation: some TransferRepresentation {
        DataRepresentation(exportedContentType: .pdf) { report in report.bytes }
            .suggestedFileName("Report.pdf")
    }

    static func validPassword(_ value: String) -> Bool {
        (12...32).contains(value.utf8.count) &&
            value.utf8.allSatisfy { (32...126).contains($0) } &&
            !value.trimmingCharacters(in: .whitespaces).isEmpty
    }

    static func make(text: String, password: String) -> ProtectedReport? {
        guard SummaryShare.valid(text), validPassword(password) else { return nil }
        let page = CGRect(x: 0, y: 0, width: 595, height: 842)
        let area = CGPath(rect: page.insetBy(dx: 44, dy: 52), transform: nil)
        let copy = NSAttributedString(string: text, attributes: [
            .font: UIFont.systemFont(ofSize: 13), .foregroundColor: UIColor.black
        ])
        let layout = CTFramesetterCreateWithAttributedString(copy as CFAttributedString)
        var offset = 0
        var pages = 0
        // Draw the next visible range, including wrapped lines and non-ASCII characters.
        let original = UIGraphicsPDFRenderer(bounds: page).pdfData { renderer in
            while offset < copy.length {
                let frame = CTFramesetterCreateFrame(layout, CFRangeMake(offset, 0), area, nil)
                let visible = CTFrameGetVisibleStringRange(frame)
                guard visible.location == offset, visible.length > 0 else { break }
                renderer.beginPage()
                let graphics = renderer.cgContext
                graphics.saveGState()
                graphics.textMatrix = .identity
                graphics.translateBy(x: 0, y: page.height)
                graphics.scaleBy(x: 1, y: -1)
                CTFrameDraw(frame, graphics)
                graphics.restoreGState()
                offset += visible.length
                pages += 1
            }
        }
        // Reject partial output and files which open without the patient's password.
        guard offset == copy.length, pages > 0, let source = PDFDocument(data: original),
              let data = source.dataRepresentation(options: [
                PDFDocumentWriteOption.userPasswordOption: password,
                PDFDocumentWriteOption.ownerPasswordOption: UUID().uuidString
              ]), let check = PDFDocument(data: data), check.isEncrypted, check.isLocked,
              check.unlock(withPassword: password), !check.isLocked, check.pageCount == pages,
              check.page(at: pages - 1) != nil else { return nil }
        return ProtectedReport(bytes: data)
    }
}

struct ProtectReportView: View {
    let text: String
    @Environment(\.dismiss) private var dismiss
    @Environment(\.scenePhase) private var phase
    @State private var first = ""
    @State private var repeatPassword = ""
    @State private var approved = false
    @State private var report: ProtectedReport?
    @State private var failed = false

    private func clear() {
        first = ""
        repeatPassword = ""
        approved = false
        report = nil
        failed = false
    }

    var body: some View {
        NavigationStack {
            Form {
                Section {
                    Text("Confirm the person and receiving device. Tell them the password separately in person. A received copy cannot be recalled.")
                    if let report {
                        ShareLink(item: report) {
                            Label("Choose recipient", systemImage: "square.and.arrow.up")
                        }
                        Button("Discard PDF", role: .destructive) { clear() }
                    } else {
                        SecureField("PDF password", text: $first)
                        SecureField("Repeat PDF password", text: $repeatPassword)
                        Toggle("I agree to give my practitioner a copy they can keep.", isOn: $approved)
                            .accessibilityIdentifier("approve-pdf")
                        Button("Protect PDF") {
                            guard approved, phase == .active, first == repeatPassword else { return }
                            report = ProtectedReport.make(text: text, password: first)
                            failed = report == nil
                            first = ""
                            repeatPassword = ""
                            approved = false
                        }
                        .disabled(!approved || !ProtectedReport.validPassword(first) || first != repeatPassword)
                        if failed {
                            Text("The PDF could not be verified. No file was shared. Try again or show the report on this phone.").foregroundStyle(.red)
                        }
                    }
                } footer: {
                    Text("Use a new password of 12 to 32 English letters, numbers, spaces or keyboard symbols. Enchiridion cannot recover it.")
                }
            }
            .navigationTitle("Share PDF")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("Close") { clear(); dismiss() } }
            }
        }
        .overlay { if phase != .active { Color(uiColor: .systemBackground).ignoresSafeArea() } }
        .onChange(of: phase) { if $0 == .background { clear() } }
        .onDisappear { clear() }
    }
}
