package com.scrobblestats.app.data.remote

import okhttp3.ResponseBody
import retrofit2.http.FieldMap
import retrofit2.http.FormUrlEncoded
import retrofit2.http.GET
import retrofit2.http.POST
import retrofit2.http.QueryMap

/**
 * Official Last.fm API (https://ws.audioscrobbler.com/2.0/). Raw bodies are parsed defensively
 * by [LastFmClient] because Last.fm mixes strings/numbers and objects/arrays.
 */
interface LastFmApi {
    @GET("2.0/")
    suspend fun get(@QueryMap params: Map<String, String>): ResponseBody

    @FormUrlEncoded
    @POST("2.0/")
    suspend fun post(@FieldMap params: Map<String, String>): ResponseBody
}
