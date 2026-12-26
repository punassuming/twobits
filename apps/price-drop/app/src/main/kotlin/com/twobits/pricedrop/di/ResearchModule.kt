package com.twobits.pricedrop.di

import com.twobits.pricedrop.data.research.PagePriceReader
import com.twobits.pricedrop.data.research.WebViewPagePriceReader
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

@Module
@InstallIn(SingletonComponent::class)
abstract class ResearchModule {
    @Binds
    abstract fun pagePriceReader(reader: WebViewPagePriceReader): PagePriceReader
}
