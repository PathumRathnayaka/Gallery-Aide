package com.example.offlinegallery.di

import com.example.offlinegallery.ml.embedding.BgeOnnxEmbedder
import com.example.offlinegallery.ml.embedding.TextEmbedder
import com.example.offlinegallery.ml.vlm.ImageCaptioner
import com.example.offlinegallery.ml.vlm.SmolVlmEngine
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

/** Hilt bindings for local VLM and text embedding inference engines. */
@Module
@InstallIn(SingletonComponent::class)
abstract class MlModule {

    @Binds
    @Singleton
    abstract fun bindTextEmbedder(impl: BgeOnnxEmbedder): TextEmbedder

    @Binds
    @Singleton
    abstract fun bindImageCaptioner(impl: SmolVlmEngine): ImageCaptioner
}
