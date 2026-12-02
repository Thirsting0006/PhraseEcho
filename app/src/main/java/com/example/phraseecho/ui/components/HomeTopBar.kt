package com.example.phraseecho.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.FilterList
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.example.phraseecho.data.local.entity.Category
import com.example.phraseecho.domain.EntryType
import com.example.phraseecho.domain.UiStrings
import com.example.phraseecho.domain.model.LibraryFilter
import com.example.phraseecho.ui.screens.HomeTopBarMode
import com.example.phraseecho.ui.theme.SageGreen
import com.example.phraseecho.ui.theme.PhraseEchoColors
import com.example.phraseecho.ui.viewmodel.CategoryCountInfo

private val TopControlBorderWidth = 0.75.dp
private val TopControlHeight = 44.dp
private val GroupedTopControlWidth = 104.dp
private val GroupedTopControlItemWidth = 52.dp

/**
 * One transparent, fixed-height home toolbar. Every mode occupies the same
 * height so opening search or filters never moves the library list.
 */
@Composable
fun HomeTopBar(
    mode: HomeTopBarMode,
    selectedCount: Int,
    searchQuery: String,
    searchFocusRequester: FocusRequester,
    categories: List<Category>,
    selectedCategoryId: Long?,
    categoryCounts: Map<Long, CategoryCountInfo>,
    currentFilter: LibraryFilter,
    progressCounts: Map<LibraryFilter, Int>,
    selectedType: EntryType?,
    typeCounts: Map<EntryType, Int>,
    currentCategoryName: String,
    uiStrings: UiStrings,
    onSearchQueryChange: (String) -> Unit,
    onFilterSelected: (LibraryFilter) -> Unit,
    onTypeSelected: (EntryType?) -> Unit,
    onCategorySelected: (Long?) -> Unit,
    onSearchOpen: () -> Unit,
    onSearchClose: () -> Unit,
    onFilterOpen: () -> Unit,
    onFilterClose: () -> Unit,
    onResetFilters: () -> Unit,
    onSettings: () -> Unit,
    onCancelSelection: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = PhraseEchoColors.current
    val borderColor = colors.primaryText.copy(alpha = 0.14f)

    Column(
        modifier = modifier
            .fillMaxWidth()
            .windowInsetsPadding(WindowInsets.statusBars)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(60.dp)
                .background(
                    Brush.verticalGradient(
                        colorStops = arrayOf(
                            0f to colors.surfaceElevated.copy(alpha = 0.76f),
                            0.58f to colors.surfaceElevated.copy(alpha = 0.58f),
                            0.84f to colors.surfaceElevated.copy(alpha = 0.22f),
                            1f to Color.Transparent
                        )
                    )
                )
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            when (mode) {
                HomeTopBarMode.BROWSE -> {
                    val filtersApplied = hasActiveLibraryFilters(
                        selectedCategoryId = selectedCategoryId,
                        selectedType = selectedType,
                        currentFilter = currentFilter
                    )

                    Surface(
                        modifier = Modifier
                            .width(GroupedTopControlWidth)
                            .height(TopControlHeight),
                        shape = CircleShape,
                        color = colors.surfaceElevated,
                        border = BorderStroke(TopControlBorderWidth, borderColor),
                        shadowElevation = 0.dp
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconButton(
                                onClick = onSearchOpen,
                                modifier = Modifier
                                    .width(GroupedTopControlItemWidth)
                                    .height(TopControlHeight)
                                    .semantics { contentDescription = uiStrings.a11ySearch }
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Search,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            IconButton(
                                onClick = onFilterOpen,
                                modifier = Modifier
                                    .width(GroupedTopControlItemWidth)
                                    .height(TopControlHeight)
                                    .semantics { contentDescription = uiStrings.filterTitle }
                            ) {
                                Box(modifier = Modifier.size(24.dp)) {
                                    Icon(
                                        imageVector = Icons.Outlined.FilterList,
                                        contentDescription = null,
                                        tint = if (filtersApplied) {
                                            colors.secondary
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        },
                                        modifier = Modifier.fillMaxSize()
                                    )
                                    if (filtersApplied) {
                                        Box(
                                            modifier = Modifier
                                                .align(Alignment.TopEnd)
                                                .offset(x = 4.dp, y = (-3).dp)
                                                .size(6.dp)
                                                .background(colors.secondary, CircleShape)
                                        )
                                    }
                                }
                            }
                        }
                    }

                    Spacer(modifier = Modifier.weight(1f))

                    TopCircleButton(
                        onClick = onSettings,
                        contentDescription = uiStrings.settingsTitle,
                        borderColor = borderColor
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Settings,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                HomeTopBarMode.SEARCH -> {
                    HomeSearchControl(
                        searchQuery = searchQuery,
                        onSearchQueryChange = onSearchQueryChange,
                        focusRequester = searchFocusRequester,
                        placeholder = uiStrings.librarySearchPlaceholder,
                        borderColor = borderColor,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    TopCircleButton(
                        onClick = onSearchClose,
                        contentDescription = uiStrings.a11yCloseSearch,
                        borderColor = borderColor
                    ) {
                        Icon(Icons.Default.Close, contentDescription = null)
                    }
                }

                HomeTopBarMode.FILTER -> {
                    LibraryFilterRow(
                        categories = categories,
                        selectedCategoryId = selectedCategoryId,
                        categoryCounts = categoryCounts,
                        currentFilter = currentFilter,
                        progressCounts = progressCounts,
                        onFilterSelected = onFilterSelected,
                        selectedType = selectedType,
                        typeCounts = typeCounts,
                        onTypeSelected = onTypeSelected,
                        onCategorySelected = onCategorySelected,
                        currentCategoryName = currentCategoryName,
                        onReset = onResetFilters,
                        uiStrings = uiStrings,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    TopCircleButton(
                        onClick = onFilterClose,
                        contentDescription = uiStrings.a11yCloseFilter,
                        borderColor = borderColor
                    ) {
                        Icon(Icons.Default.Close, contentDescription = null)
                    }
                }

                HomeTopBarMode.SELECTION -> {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(TopControlHeight),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = uiStrings.librarySelectedCount.format(selectedCount),
                            style = MaterialTheme.typography.titleMedium
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    TopCircleButton(
                        onClick = onCancelSelection,
                        contentDescription = uiStrings.a11yCancelSelection,
                        borderColor = borderColor
                    ) {
                        Icon(Icons.Default.Close, contentDescription = null)
                    }
                }
            }
        }
    }
}

@Composable
private fun HomeSearchControl(
    searchQuery: String,
    onSearchQueryChange: (String) -> Unit,
    focusRequester: FocusRequester,
    placeholder: String,
    borderColor: Color,
    modifier: Modifier = Modifier
) {
    val keyboardController = LocalSoftwareKeyboardController.current
    val colors = PhraseEchoColors.current

    Surface(
        modifier = modifier.height(TopControlHeight),
        shape = CircleShape,
        color = colors.surfaceElevated,
        border = BorderStroke(TopControlBorderWidth, borderColor),
        shadowElevation = 0.dp
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Outlined.Search,
                contentDescription = null,
                modifier = Modifier.size(20.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            BasicTextField(
                value = searchQuery,
                onValueChange = onSearchQueryChange,
                modifier = Modifier
                    .weight(1f)
                    .focusRequester(focusRequester),
                singleLine = true,
                textStyle = MaterialTheme.typography.bodyLarge.copy(
                    color = MaterialTheme.colorScheme.onSurface
                ),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(
                    onSearch = { keyboardController?.hide() }
                ),
                decorationBox = { innerTextField ->
                    Box(contentAlignment = Alignment.CenterStart) {
                        if (searchQuery.isEmpty()) {
                            Text(
                                text = placeholder,
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        innerTextField()
                    }
                }
            )
        }
    }
}

@Composable
private fun TopCircleButton(
    onClick: () -> Unit,
    contentDescription: String,
    borderColor: Color,
    content: @Composable () -> Unit
) {
    val colors = PhraseEchoColors.current
    Surface(
        onClick = onClick,
        modifier = Modifier
            .size(TopControlHeight)
            .semantics { this.contentDescription = contentDescription },
        shape = CircleShape,
        color = colors.surfaceElevated,
        border = BorderStroke(TopControlBorderWidth, borderColor),
        shadowElevation = 0.dp
    ) {
        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier.size(24.dp),
                contentAlignment = Alignment.Center
            ) {
                content()
            }
        }
    }
}
