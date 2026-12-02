import SwiftUI

internal struct ReviewEditSheet: View {
    @Environment(\.dismiss) private var dismiss
    let entry: EntrySnapshot
    let categories: [CategorySnapshot]
    let onSave: (String, String, String, String, Int64) async -> String?

    @State private var text: String
    @State private var translation: String
    @State private var phonetic: String
    @State private var notes: String
    @State private var categoryID: Int64
    @State private var isSaving = false
    @State private var saveError: String?

    init(
        entry: EntrySnapshot,
        categories: [CategorySnapshot],
        onSave: @escaping (String, String, String, String, Int64) async -> String?
    ) {
        self.entry = entry
        self.categories = categories
        self.onSave = onSave
        _text = State(initialValue: entry.text)
        _translation = State(initialValue: entry.translation)
        _phonetic = State(initialValue: entry.phonetic ?? "")
        _notes = State(initialValue: entry.notes ?? "")
        _categoryID = State(initialValue: entry.categoryID)
    }

    var body: some View {
        NavigationStack {
            Form {
                Section("内容") {
                    TextField("短语", text: $text, axis: .vertical)
                    TextField("翻译", text: $translation, axis: .vertical)
                    TextField("音标", text: $phonetic)
                    TextEditor(text: $notes)
                        .frame(minHeight: 90)
                        .overlay(alignment: .topLeading) {
                            if notes.isEmpty {
                                Text("备注")
                                    .foregroundStyle(.tertiary)
                                    .padding(.top, 8)
                                    .padding(.leading, 5)
                                    .allowsHitTesting(false)
                            }
                        }
                }
                Section("分类") {
                    Picker("分类", selection: $categoryID) {
                        ForEach(categories, id: \.id) { category in
                            Text(category.name).tag(category.id)
                        }
                    }
                }
                if let saveError {
                    Section {
                        Label(saveError, systemImage: "exclamationmark.triangle.fill")
                            .foregroundStyle(PhraseEchoColors.error)
                    }
                }
            }
            .navigationTitle("编辑条目")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("取消") { dismiss() }
                }
                ToolbarItem(placement: .confirmationAction) {
                    Button("保存") {
                        Task {
                            isSaving = true
                            saveError = await onSave(text, translation, phonetic, notes, categoryID)
                            isSaving = false
                            if saveError == nil { dismiss() }
                        }
                    }
                    .disabled(isSaving || text.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)
                }
            }
        }
    }
}
