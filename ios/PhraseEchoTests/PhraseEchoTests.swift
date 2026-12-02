import XCTest
@testable import PhraseEcho

final class PhraseEchoTests: XCTestCase {
    func testAppUsesStableBundleIdentifier() {
        XCTAssertEqual(Bundle.main.bundleIdentifier, "com.thirsting0006.phraseecho")
    }
}
