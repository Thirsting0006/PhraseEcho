package com.example.phraseecho.domain

/**
 * Text normalization and EntryType classification utility.
 *
 * Normalization rules for deduplication:
 * 1. Expand common English contractions (e.g. I'm -> I am)
 * 2. Convert to lowercase
 * 3. Strip punctuation
 * 4. Collapse whitespace
 */
object TextNormalizer {

    /** Normalizes source text for deduplication comparison. */
    fun normalize(input: String): String {
        android.util.Log.d("TextNormalizer", "🔍 Input: '$input'")
        
        val result = input.trim()
            .lowercase() // Lowercase first
            // Expand common English contractions
            .replace("i'm", "i am")
            .replace("he's", "he is")
            .replace("she's", "she is")
            .replace("it's", "it is")
            .replace("that's", "that is")
            .replace("what's", "what is")
            .replace("there's", "there is")
            .replace("here's", "here is")
            .replace("we're", "we are")
            .replace("you're", "you are")
            .replace("they're", "they are")
            .replace("i've", "i have")
            .replace("we've", "we have")
            .replace("you've", "you have")
            .replace("they've", "they have")
            .replace("i'll", "i will")
            .replace("he'll", "he will")
            .replace("she'll", "she will")
            .replace("we'll", "we will")
            .replace("you'll", "you will")
            .replace("they'll", "they will")
            .replace("i'd", "i would")
            .replace("he'd", "he would")
            .replace("she'd", "she would")
            .replace("we'd", "we would")
            .replace("you'd", "you would")
            .replace("they'd", "they would")
            .replace("isn't", "is not")
            .replace("aren't", "are not")
            .replace("wasn't", "was not")
            .replace("weren't", "were not")
            .replace("hasn't", "has not")
            .replace("haven't", "have not")
            .replace("hadn't", "had not")
            .replace("doesn't", "does not")
            .replace("don't", "do not")
            .replace("didn't", "did not")
            .replace("won't", "will not")
            .replace("wouldn't", "would not")
            .replace("shouldn't", "should not")
            .replace("couldn't", "could not")
            .replace("can't", "cannot")
            .replace("mightn't", "might not")
            .replace("mustn't", "must not")
            // Strip punctuation
            .filter { it.isLetterOrDigit() || it.isWhitespace() }
            // Collapse whitespace
            .replace("\\s+".toRegex(), " ")
            .trim()
        
        android.util.Log.d("TextNormalizer", "🔍 Output: '$result'")
        return result
    }

    /**
     * Normalizes translation text across all supported languages:
     * lowercases, strips Unicode punctuation/symbols (plus defensive CJK punctuation),
     * and collapses whitespace.
     */
    fun normalizeTranslation(input: String): String {
        android.util.Log.d("TextNormalizer", "🌐 Translation Input: '$input'")

        val result = input
            .trim()
            .lowercase()
            // Step 1: Strip Unicode punctuation and symbols
            .replace(Regex("[\\p{P}\\p{S}]"), "")
            // Step 2: Defensively strip common full-width CJK punctuation
            .let { text ->
                if (text.any { it in '\u4E00'..'\u9FFF' }) {
                    text.replace("，", "").replace("。", "")
                        .replace("！", "").replace("？", "")
                        .replace("；", "").replace("：", "")
                        .replace(""", "").replace(""", "")
                        .replace("'", "").replace("'", "")
                        .replace("、", "")
                        .replace("《", "").replace("》", "")
                        .replace("（", "").replace("）", "")
                } else {
                    text
                }
            }
            // Step 3: Collapse whitespace to single spaces
            .replace(Regex("\\s+"), " ")
            .trim()

        android.util.Log.d("TextNormalizer", "🌐 Translation Output: '$result'")
        return result
    }

    /**
     * Classifies [text] as [EntryType.WORD] or [EntryType.SENTENCE] with CJK-aware thresholds:
     * 1. Contains whitespace -> SENTENCE
     * 2. Contains sentence punctuation -> SENTENCE
     * 3. Length threshold: CJK length > 2 -> SENTENCE; non-CJK length > 25 -> SENTENCE
     * 4. Otherwise -> WORD
     */
    fun determineType(text: String): EntryType {
        val trimmed = text.trim()
        
        // Rule 1: Contains whitespace
        if (trimmed.contains(' ')) {
            android.util.Log.d("TextNormalizer", "判定为句子：包含空格")
            return EntryType.SENTENCE
        }
        
        // Rule 2: Contains sentence punctuation
        val sentencePunctuation = setOf(
            '.', '!', '?', ';', ':', // Latin punctuation
            '。', '！', '？', '；', '：', // CJK sentence punctuation
            '、', '，', // CJK commas
            '¡', '¿' // Spanish inverted marks
        )
        if (trimmed.any { it in sentencePunctuation }) {
            android.util.Log.d("TextNormalizer", "判定为句子：包含标点符号")
            return EntryType.SENTENCE
        }
        
        // Rule 3: CJK-aware length threshold
        val hasCJK = trimmed.any { char ->
            char in '\u4E00'..'\u9FFF' ||  // CJK Unified Ideographs
            char in '\u3040'..'\u309F' ||  // Hiragana
            char in '\u30A0'..'\u30FF' ||  // Katakana
            char in '\uAC00'..'\uD7AF'     // Hangul
        }
        
        if (hasCJK) {
            // CJK: 1-2 chars -> WORD; 3+ chars -> SENTENCE (phrase/expression unit)
            if (trimmed.length > 2) {
                android.util.Log.d("TextNormalizer", "判定为句子：CJK文本长度>2 (${trimmed.length})")
                return EntryType.SENTENCE
            }
        } else {
            // Non-CJK: length > 25 -> SENTENCE
            if (trimmed.length > 25) {
                android.util.Log.d("TextNormalizer", "判定为句子：西文长度>25 (${trimmed.length})")
                return EntryType.SENTENCE
            }
        }
        
        android.util.Log.d("TextNormalizer", "判定为单词 (长度=${trimmed.length}, hasCJK=$hasCJK)")
        return EntryType.WORD
    }


}

