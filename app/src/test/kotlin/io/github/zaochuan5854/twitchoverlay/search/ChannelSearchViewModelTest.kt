package io.github.zaochuan5854.twitchoverlay.search

import io.github.zaochuan5854.twitchoverlay.MainDispatcherRule
import io.github.zaochuan5854.twitchoverlay.recent.RecentChannel
import io.github.zaochuan5854.twitchoverlay.recent.RecentChannelsRepository
import io.github.zaochuan5854.twitchoverlay.twitch.search.ChannelSearchException
import io.github.zaochuan5854.twitchoverlay.twitch.search.ChannelSearchResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ChannelSearchViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private class FakeRecentChannelsRepository(
        initial: List<RecentChannel> = emptyList(),
    ) : RecentChannelsRepository {
        private val state = MutableStateFlow(initial)
        override val recentChannels: Flow<List<RecentChannel>> = state
        override suspend fun update(transform: (List<RecentChannel>) -> List<RecentChannel>) {
            state.value = transform(state.value)
        }
    }

    private fun result(login: String) = ChannelSearchResult(
        id = login,
        login = login,
        displayName = login,
        profileImageUrl = null,
        stream = null,
    )

    @Test
    fun searchRunsOnlyAfter300msOfInactivity() = runTest(mainDispatcherRule.testDispatcher) {
        val calls = mutableListOf<String>()
        val search = FakeChannelSearch { query ->
            calls += query
            listOf(result(query))
        }
        val viewModel = ChannelSearchViewModel(search, FakeRecentChannelsRepository())
        runCurrent()

        viewModel.onQueryChange("abc")
        advanceTimeBy(299)
        runCurrent()
        assertTrue(calls.isEmpty())
        assertTrue(viewModel.uiState.value.isLoading)

        advanceTimeBy(1)
        runCurrent()
        assertEquals(listOf("abc"), calls)
        assertEquals(listOf("abc"), viewModel.uiState.value.results.map { it.login })
        assertFalse(viewModel.uiState.value.isLoading)
        assertNull(viewModel.uiState.value.errorMessage)
        assertTrue(viewModel.uiState.value.hasSearched)
    }

    @Test
    fun oldSearchIsCancelledWhenQueryChanges() = runTest(mainDispatcherRule.testDispatcher) {
        val calls = mutableListOf<String>()
        var firstSearchCancelled = false
        val search = FakeChannelSearch { query ->
            calls += query
            if (query == "first") {
                try {
                    delay(1_000)
                } catch (e: CancellationException) {
                    firstSearchCancelled = true
                    throw e
                }
                listOf(result("first"))
            } else {
                listOf(result("second"))
            }
        }
        val viewModel = ChannelSearchViewModel(search, FakeRecentChannelsRepository())
        runCurrent()

        viewModel.onQueryChange("first")
        advanceTimeBy(300)
        runCurrent()
        assertEquals(listOf("first"), calls)

        viewModel.onQueryChange("second")
        runCurrent()
        assertTrue(firstSearchCancelled)

        advanceTimeBy(300)
        runCurrent()
        assertEquals(listOf("first", "second"), calls)
        assertEquals(listOf("second"), viewModel.uiState.value.results.map { it.login })

        advanceTimeBy(2_000)
        runCurrent()
        assertEquals(listOf("second"), viewModel.uiState.value.results.map { it.login })
    }

    @Test
    fun blankQueryDoesNotSearchAndKeepsRecentHistory() = runTest(mainDispatcherRule.testDispatcher) {
        val calls = mutableListOf<String>()
        val search = FakeChannelSearch { query ->
            calls += query
            listOf(result(query))
        }
        val repository = FakeRecentChannelsRepository(
            listOf(RecentChannel(login = "recent", displayName = "Recent"))
        )
        val viewModel = ChannelSearchViewModel(search, repository)
        runCurrent()

        viewModel.onQueryChange("   ")
        advanceTimeBy(1_000)
        runCurrent()

        assertTrue(calls.isEmpty())
        val state = viewModel.uiState.value
        assertTrue(state.results.isEmpty())
        assertFalse(state.isLoading)
        assertNull(state.errorMessage)
        assertFalse(state.hasSearched)
        assertEquals(listOf("recent"), state.recentChannels.map { it.login })
    }

    @Test
    fun clearingQueryClearsResultsAndDoesNotSearchBlank() = runTest(mainDispatcherRule.testDispatcher) {
        val calls = mutableListOf<String>()
        val search = FakeChannelSearch { query ->
            calls += query
            listOf(result(query))
        }
        val viewModel = ChannelSearchViewModel(search, FakeRecentChannelsRepository())
        runCurrent()

        viewModel.onQueryChange("abc")
        advanceTimeBy(300)
        runCurrent()
        assertEquals(listOf("abc"), calls)
        assertEquals(1, viewModel.uiState.value.results.size)

        viewModel.onQueryChange("  ")
        advanceTimeBy(1_000)
        runCurrent()
        assertEquals(listOf("abc"), calls)
        assertTrue(viewModel.uiState.value.results.isEmpty())
        assertFalse(viewModel.uiState.value.isLoading)
        assertFalse(viewModel.uiState.value.hasSearched)
    }

    @Test
    fun searchErrorIsExposedInState() = runTest(mainDispatcherRule.testDispatcher) {
        val search = FakeChannelSearch {
            throw ChannelSearchException("network down")
        }
        val viewModel = ChannelSearchViewModel(search, FakeRecentChannelsRepository())
        runCurrent()

        viewModel.onQueryChange("abc")
        advanceTimeBy(300)
        runCurrent()

        val state = viewModel.uiState.value
        assertFalse(state.isLoading)
        assertEquals("network down", state.errorMessage)
        assertTrue(state.results.isEmpty())
        assertTrue(state.hasSearched)
    }

    @Test
    fun resultsKeepOrderReturnedByChannelSearch() = runTest(mainDispatcherRule.testDispatcher) {
        val ordered = listOf(result("zeta"), result("alpha"), result("middle"))
        val search = FakeChannelSearch { ordered }
        val viewModel = ChannelSearchViewModel(search, FakeRecentChannelsRepository())
        runCurrent()

        viewModel.onQueryChange("q")
        advanceTimeBy(300)
        runCurrent()

        assertEquals(
            listOf("zeta", "alpha", "middle"),
            viewModel.uiState.value.results.map { it.login },
        )
    }

    @Test
    fun recentChannelsAreNewestFirstAndLimitedToTen() = runTest(mainDispatcherRule.testDispatcher) {
        val repository = FakeRecentChannelsRepository()
        val viewModel = ChannelSearchViewModel(FakeChannelSearch(), repository)
        runCurrent()

        repeat(12) { index ->
            viewModel.addRecentChannel(
                RecentChannel(login = "channel$index", displayName = "Channel $index")
            )
        }
        advanceUntilIdle()

        val recent = viewModel.uiState.value.recentChannels
        assertEquals(10, recent.size)
        assertEquals(
            (11 downTo 2).map { "channel$it" },
            recent.map { it.login },
        )
    }

    @Test
    fun addingExistingChannelMovesItToFront() = runTest(mainDispatcherRule.testDispatcher) {
        val repository = FakeRecentChannelsRepository()
        val viewModel = ChannelSearchViewModel(FakeChannelSearch(), repository)
        runCurrent()

        viewModel.addRecentChannel(RecentChannel(login = "a", displayName = "A"))
        viewModel.addRecentChannel(RecentChannel(login = "b", displayName = "B"))
        viewModel.addRecentChannel(RecentChannel(login = "c", displayName = "C"))
        viewModel.addRecentChannel(RecentChannel(login = "A", displayName = "A again"))
        advanceUntilIdle()

        val recent = viewModel.uiState.value.recentChannels
        assertEquals(listOf("A", "c", "b"), recent.map { it.login })
        assertEquals("A again", recent.first().displayName)
    }
}
