import SwiftUI

struct PhraseListRow: View {
    static let selectionGreen = PhraseEchoColors.secondaryBrand

    let entry: EntrySnapshot
    let selectionMode: Bool
    let isSelected: Bool
    let isSpeechStarting: Bool

    init(
        entry: EntrySnapshot,
        selectionMode: Bool = false,
        isSelected: Bool = false,
        isSpeechStarting: Bool = false
    ) {
        self.entry = entry
        self.selectionMode = selectionMode
        self.isSelected = isSelected
        self.isSpeechStarting = isSpeechStarting
    }

    var body: some View {
        HStack(spacing: 8) {
            leadingIcon

            VStack(alignment: .leading, spacing: 2) {
                Text(entry.text)
                    .font(.body.weight(.medium))
                    .fixedSize(horizontal: false, vertical: true)

                if let phonetic = entry.phonetic?.trimmingCharacters(in: .whitespacesAndNewlines), !phonetic.isEmpty {
                    Text(phonetic)
                        .font(.footnote)
                        .foregroundStyle(.tint)
                        .lineLimit(1)
                }

                if !entry.translation.isEmpty {
                    Text(entry.translation)
                        .font(.subheadline)
                        .foregroundStyle(.secondary)
                        .fixedSize(horizontal: false, vertical: true)
                }

                if let notes = entry.notes?.replacingOccurrences(of: "\n", with: " "), !notes.isEmpty {
                    Text(notes)
                        .font(.caption)
                        .foregroundStyle(.tertiary)
                        .lineLimit(1)
                }
            }

            Spacer(minLength: 8)

            Group {
                if isSpeechStarting {
                    ProgressView()
                        .controlSize(.small)
                        .tint(PhraseEchoColors.secondaryText)
                } else {
                    Image(systemName: "speaker.wave.2.fill")
                        .font(.subheadline)
                        .foregroundStyle(Color.secondary)
                }
            }
            .frame(width: 24, height: 24)
        }
        .padding(.vertical, 8)
        .frame(maxWidth: .infinity, alignment: .leading)
        .contentShape(RoundedRectangle(cornerRadius: 16))
    }

    private var leadingIcon: some View {
        Group {
            if selectionMode {
                Image(systemName: isSelected ? "checkmark.circle.fill" : "circle")
                    .font(.system(size: 18, weight: .medium))
                    .foregroundStyle(isSelected ? Self.selectionGreen : .secondary)
            } else {
                statusIcon
            }
        }
        .frame(width: 20, height: 20)
        .accessibilityHidden(true)
    }

    private var statusIcon: some View {
        Image(systemName: entry.isMastered ? "star.fill" : entry.totalReviews == 0 ? "circle.fill" : "chart.bar.fill")
            .font(.system(size: entry.totalReviews == 0 ? 8 : 14))
            .foregroundStyle(.secondary.opacity(0.55))
            .frame(width: 20, height: 20)
    }
}

struct PhraseReviewMarker: View {
    let reviewCount: Int

    var body: some View {
        HStack(spacing: 4) {
            Image(systemName: "arrow.triangle.2.circlepath")
                .font(.caption.weight(.medium))
            Text("\(reviewCount)")
                .font(.caption.weight(.medium))
        }
        .foregroundStyle(PhraseEchoColors.primary)
        .accessibilityElement(children: .ignore)
        .accessibilityLabel("复习 \(reviewCount) 次")
    }
}
