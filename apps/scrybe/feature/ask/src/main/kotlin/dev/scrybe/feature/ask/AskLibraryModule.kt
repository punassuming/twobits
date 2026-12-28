package dev.scrybe.feature.ask

import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dev.scrybe.core.localai.SearchableLibrarySource

/** The library search by meaning embeds ahead of time is the one Ask reads. */
@Module
@InstallIn(SingletonComponent::class)
abstract class AskLibraryModule {
    @Binds
    abstract fun searchableLibrarySource(library: RoomAskLibrary): SearchableLibrarySource
}
