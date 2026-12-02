import Foundation

/// Runtime messages that are not created directly by a SwiftUI text view.
/// Static SwiftUI labels continue to use LocalizedStringKey extraction, while
/// these values explicitly resolve through the same String Catalog.
public enum AppStrings {
    public static func text(_ key: String) -> String {
        String(localized: String.LocalizationValue(key))
    }
}
