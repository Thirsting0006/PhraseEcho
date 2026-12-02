import Foundation

extension ReviewState {
    /// Switches the in-place Review screen between Daily and foreground Radio.
    /// The Daily queue/card state is intentionally untouched while Radio is active.
    public func setMode(_ newMode: ReviewMode) async {
        guard !isSubmitting, !isChangingQueue, mode != newMode else { return }
        preferences?.reviewRadioModeEnabled = newMode == .radio
        switch newMode {
        case .daily:
            await flushPendingRetrain()
            radioLoadGeneration &+= 1
            radioLoadTask?.cancel()
            radioLoadTask = nil
            stopRadio()
            mode = .daily
        case .radio:
            guard let language = lockedLanguage ?? selectedLanguage else {
                radioQueue = []
                radioIndex = 0
                radioError = AppStrings.text("请选择学习语言")
                mode = .radio
                return
            }
            mode = .radio
            await loadRadioQueue(language: language, categoryID: selectedCategoryID)
        }
    }

    public func setRadioScope(_ newScope: RadioPlayScope) async {
        guard radioScope != newScope else { return }
        radioScope = newScope
        preferences?.reviewRadioScope = newScope
        guard mode == .radio, let language = lockedLanguage ?? selectedLanguage else { return }
        await loadRadioQueue(language: language, categoryID: lockedCategoryID ?? selectedCategoryID)
    }

    public func requestRadioRetrain(_ entry: EntrySnapshot? = nil) {
        guard let target = entry ?? radioCurrentEntry,
              target.isMastered,
              !retrainedEntryIDs.contains(target.id),
              let language = radioLanguage ?? lockedLanguage ?? selectedLanguage else { return }
        if pendingRetrainEntryID == target.id { return }
        if let previousID = pendingRetrainEntryID,
           let previousLanguage = pendingRetrainLanguage {
            retrainUndoTask?.cancel()
            retrainUndoTask = nil
            Task { @MainActor [weak self] in
                await self?.commitPendingRetrain(entryID: previousID, language: previousLanguage)
            }
        }
        pendingRetrainEntryID = target.id
        pendingRetrainLanguage = language
        retrainUndoTask?.cancel()
        let duration = retrainUndoDuration
        let targetID = target.id
        retrainUndoTask = Task { @MainActor [weak self] in
            guard let self else { return }
            await self.radioDelay(duration)
            guard !Task.isCancelled, self.pendingRetrainEntryID == targetID else { return }
            await self.flushPendingRetrain()
        }
    }

    public func undoRadioRetrain() {
        retrainUndoTask?.cancel()
        retrainUndoTask = nil
        pendingRetrainEntryID = nil
        pendingRetrainLanguage = nil
    }

    public func flushPendingRetrain() async {
        guard let entryID = pendingRetrainEntryID,
              let language = pendingRetrainLanguage else { return }
        retrainUndoTask?.cancel()
        retrainUndoTask = nil
        pendingRetrainEntryID = nil
        pendingRetrainLanguage = nil
        await commitPendingRetrain(entryID: entryID, language: language)
    }

    public func setRadioCategory(_ categoryID: Int64?) async {
        guard !isSubmitting, !isLoadingQueue, mode == .radio, let language = lockedLanguage ?? selectedLanguage else { return }
        guard lockedLanguage != nil else {
            // An empty Daily round has no locked queue to reload; keep the
            // selected preference and apply the requested Radio-only scope.
            selectedCategoryID = categoryID
            preferences?.reviewCategoryID = categoryID
            await loadRadioQueue(language: language, categoryID: categoryID)
            return
        }
        let previousLockedCategoryID = lockedCategoryID
        guard let request = registerCategorySelection(categoryID) else {
            // Selecting the already-locked category does not need a Daily
            // query, but Radio still refreshes its in-memory scope.
            await loadRadioQueue(language: language, categoryID: lockedCategoryID)
            return
        }
        let loaded = await loadCategory(request)
        guard mode == .radio else { return }
        if !loaded {
            // A failed request restores the prior locked scope. A stale
            // request, superseded by a newer category selection, must not
            // reload Radio at all.
            guard selectedCategoryID == previousLockedCategoryID,
                  lockedCategoryID == previousLockedCategoryID else { return }
        }
        await loadRadioQueue(language: language, categoryID: lockedCategoryID)
    }

    public func toggleRadioPlayback() {
        if radioIsPlaying {
            stopRadio()
        } else {
            startRadio()
        }
    }

    public func startRadio() {
        guard mode == .radio, !radioQueue.isEmpty, radioCurrentEntry != nil,
              let language = lockedLanguage ?? selectedLanguage else { return }
        radioGeneration &+= 1
        let generation = radioGeneration
        radioPlaybackTask?.cancel()
        radioIsPlaying = true
        radioError = nil
        radioPlaybackTask = Task { @MainActor [weak self] in
            await self?.playRadioLoop(language: language, generation: generation)
        }
    }

    public func stopRadio() {
        radioGeneration &+= 1
        radioPlaybackTask?.cancel()
        radioPlaybackTask = nil
        radioIsPlaying = false
        stopSpeaking()
    }

    public func radioNext() {
        guard !radioQueue.isEmpty else { return }
        let resumePlayback = radioIsPlaying
        if resumePlayback { stopRadio() }
        if radioIndex < radioHistory.count - 1 {
            radioIndex += 1
            radioCurrentEntry = radioHistory[radioIndex]
        } else {
            selectNewRadioEntry()
        }
        if resumePlayback { startRadio() }
    }

    public func radioPrevious() {
        guard radioIndex > 0, radioIndex < radioHistory.count else { return }
        let resumePlayback = radioIsPlaying
        if resumePlayback { stopRadio() }
        radioIndex -= 1
        radioCurrentEntry = radioHistory[radioIndex]
        if resumePlayback { startRadio() }
    }

    internal func loadRadioQueue(language: SupportedLanguage, categoryID: Int64?) async {
        radioLoadGeneration &+= 1
        let requestGeneration = radioLoadGeneration
        radioLoadTask?.cancel()
        let task = Task { @MainActor [weak self] in
            guard let self else { return }
            do {
                self.stopRadio()
                self.radioError = nil
                let scope = self.radioScope
                let entries = try await self.store.radioEntries(language: language, categoryID: categoryID, scope: scope)
                let scopeCounts = try await self.store.radioScopeCounts(language: language, scope: scope)
                guard self.mode == .radio, self.radioLoadGeneration == requestGeneration else { return }
                let storedHeard = self.preferences?.radioHeardEntryIDs(language: language, categoryID: categoryID, scope: scope) ?? []
                guard self.mode == .radio, self.radioLoadGeneration == requestGeneration else { return }
                let validIDs = Set(entries.map(\.id))
                var heard = storedHeard.intersection(validIDs)
                if heard != storedHeard {
                    self.preferences?.setRadioHeardEntryIDs(heard, language: language, categoryID: categoryID, scope: scope)
                }
                if !entries.isEmpty, heard.count == entries.count {
                    heard.removeAll()
                    self.preferences?.setRadioHeardEntryIDs([], language: language, categoryID: categoryID, scope: scope)
                }
                self.radioLanguage = language
                self.radioCategoryID = categoryID
                self.radioHeardEntryIDs = heard
                self.radioQueue = entries
                self.radioTotal = entries.count
                self.radioAllCount = scopeCounts.all
                self.radioCategoryCounts = scopeCounts.byCategory
                self.radioHistory = []
                self.radioIndex = 0
                self.radioCurrentEntry = nil
                self.radioError = nil
                self.retrainedEntryIDs = []
                self.selectNewRadioEntry()
            } catch is CancellationError {
                return
            } catch {
                guard self.mode == .radio, self.radioLoadGeneration == requestGeneration else { return }
                self.radioQueue = []
                self.radioCurrentEntry = nil
                self.radioTotal = 0
                self.radioAllCount = 0
                self.radioCategoryCounts = [:]
                self.radioHistory = []
                self.radioHeardEntryIDs = []
                self.radioLanguage = nil
                self.radioCategoryID = nil
                self.radioIndex = 0
                self.radioError = String(
                    format: AppStrings.text("连续听加载失败：%@"),
                    error.localizedDescription
                )
            }
        }
        radioLoadTask = task
        await task.value
    }

    // MARK: - Private Radio Helpers

    private func commitPendingRetrain(entryID: Int64, language: SupportedLanguage) async {
        do {
            _ = try await store.retrainCompletedEntry(
                entryID: entryID,
                language: language,
                now: now(),
                failurePoint: failurePoint
            )
            retrainedEntryIDs.insert(entryID)
            if radioScope == .completedOnly {
                let scopeCounts = try? await store.radioScopeCounts(language: language, scope: radioScope)
                if let scopeCounts {
                    radioAllCount = scopeCounts.all
                    radioCategoryCounts = scopeCounts.byCategory
                }
            }
        } catch PhraseStoreError.entryNotFound,
                PhraseStoreError.entryLanguageMismatch,
                PhraseStoreError.entryNotMastered {
            statusMessage = AppStrings.text("该条目当前无法重新训练")
            statusMessageRevision &+= 1
        } catch {
            statusMessage = String(
                format: AppStrings.text("重新训练失败：%@"),
                error.localizedDescription
            )
            statusMessageRevision &+= 1
        }
    }

    private func playRadioLoop(language: SupportedLanguage, generation: UInt) async {
        var failedInRow = 0
        while !Task.isCancelled, generation == radioGeneration, radioIsPlaying, !radioQueue.isEmpty {
            guard let entry = radioCurrentEntry else { return }
            var succeeded = true
            for pass in 0..<2 {
                guard generation == radioGeneration, radioIsPlaying else { return }
                do {
                    let playbackStart = SpeechPlaybackStartCompletion { [weak self] in
                        guard let self,
                              pass == 0,
                              generation == self.radioGeneration,
                              self.radioIsPlaying else { return }
                        self.markRadioEntryHeard(entry)
                    }
                    try await speakAndWait(entry.text, language, playbackStart)
                    guard generation == radioGeneration, radioIsPlaying else { return }
                    if pass == 0 {
                        await radioDelay(.milliseconds(800))
                        guard !Task.isCancelled else { return }
                    }
                } catch is CancellationError {
                    return
                } catch {
                    guard generation == radioGeneration, radioIsPlaying else { return }
                    succeeded = false
                    failedInRow += 1
                    radioError = AppStrings.text("朗读失败，已跳过")
                    await radioDelay(.milliseconds(250))
                    guard !Task.isCancelled else { return }
                    break
                }
            }
            guard generation == radioGeneration, radioIsPlaying else { return }
            if succeeded {
                failedInRow = 0
                radioError = nil
                await radioDelay(.milliseconds(1_200))
                guard !Task.isCancelled else { return }
            }
            guard generation == radioGeneration, radioIsPlaying else { return }
            if failedInRow >= radioQueue.count {
                radioIsPlaying = false
                radioError = AppStrings.text("没有可播放的内容，连续听已停止")
                return
            }
            selectNewRadioEntry()
        }
    }

    private func markRadioEntryHeard(_ entry: EntrySnapshot) {
        let wasNew = radioHeardEntryIDs.insert(entry.id).inserted
        guard let language = radioLanguage ?? lockedLanguage ?? selectedLanguage else { return }
        if wasNew {
            preferences?.markRadioEntryHeard(entry.id, language: language, categoryID: radioCategoryID, scope: radioScope)
        }
        let timestamp = now()
        Task { [store] in
            try? await store.recordRadioExposure(entryID: entry.id, at: timestamp)
        }
    }

    private func selectNewRadioEntry() {
        guard !radioQueue.isEmpty else {
            radioCurrentEntry = nil
            return
        }
        let previousID = radioCurrentEntry?.id
        var candidates = radioQueue.filter { entry in
            !radioHeardEntryIDs.contains(entry.id)
                && !radioHistory.contains(where: { $0.id == entry.id })
        }
        if candidates.isEmpty {
            let validIDs = Set(radioQueue.map(\.id))
            if !validIDs.isEmpty, radioHeardEntryIDs.intersection(validIDs).count == validIDs.count {
                radioHeardEntryIDs.removeAll()
                if let language = radioLanguage {
                    preferences?.setRadioHeardEntryIDs([], language: language, categoryID: radioCategoryID, scope: radioScope)
                }
            }
            radioHistory = []
            radioIndex = 0
            let remaining = radioQueue.filter { !radioHeardEntryIDs.contains($0.id) }
            candidates = remaining.filter { $0.id != previousID }
            if candidates.isEmpty {
                candidates = remaining
            }
        }
        guard let selected = candidates.randomElement() else {
            radioCurrentEntry = nil
            return
        }
        radioHistory.append(selected)
        radioIndex = radioHistory.count - 1
        radioCurrentEntry = selected
    }
}
