import XCTest
import PDFKit
@testable import Enchiridion

final class ProtectedReportTests: XCTestCase {
    private let password = "Fictional visit 95"

    func testRejectsInvalidInput() {
        XCTAssertNil(ProtectedReport.make(text: "   ", password: password))
        XCTAssertNil(ProtectedReport.make(text: "Fictional", password: "short"))
        XCTAssertFalse(ProtectedReport.validPassword(String(repeating: " ", count: 12)))
        XCTAssertFalse(ProtectedReport.validPassword(String(repeating: "x", count: 33)))
        XCTAssertTrue(ProtectedReport.validPassword(String(repeating: "x", count: 32)))
    }

    func testLongReportRequiresThePasswordAndKeepsTheLastLine() throws {
        let text = "First marker\n" + String(repeating: "Fictional journal review.\n", count: 900) + "Final marker"
        let report = try XCTUnwrap(ProtectedReport.make(text: text, password: password))
        let opened = try XCTUnwrap(PDFDocument(data: report.bytes))
        XCTAssertTrue(opened.isEncrypted)
        XCTAssertTrue(opened.isLocked)
        XCTAssertFalse(opened.unlock(withPassword: "Another fictional password"))
        XCTAssertTrue(opened.isLocked)
        XCTAssertTrue(opened.unlock(withPassword: password))
        XCTAssertGreaterThan(opened.pageCount, 1)
        XCTAssertTrue(opened.page(at: 0)?.string?.contains("First marker") == true)
        XCTAssertTrue(opened.page(at: opened.pageCount - 1)?.string?.contains("Final marker") == true)
    }
}
