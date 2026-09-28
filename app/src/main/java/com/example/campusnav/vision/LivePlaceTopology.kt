package com.example.campusnav.vision

import android.content.Context
import android.util.JsonReader
import com.example.campusnav.navigation.CampusMapEdge

/** Read only the compact route-edge portion of the sample bundle; skip its telemetry. */
object LivePlaceTopology {
    fun load(context: Context): List<CampusMapEdge> = context.assets
        .open("vision_samples/samples.json").reader().buffered().use { stream ->
            JsonReader(stream).use { reader ->
                val edges = mutableListOf<CampusMapEdge>()
                reader.beginObject()
                while (reader.hasNext()) {
                    if (reader.nextName() != "route_edges") {
                        reader.skipValue()
                        continue
                    }
                    reader.beginArray()
                    while (reader.hasNext()) {
                        var from = ""
                        var to = ""
                        var cut = false
                        var steps = 1
                        reader.beginObject()
                        while (reader.hasNext()) when (reader.nextName()) {
                            "from" -> from = reader.nextString()
                            "to" -> to = reader.nextString()
                            "crosses_cut" -> cut = reader.nextBoolean()
                            "estimated_steps" -> steps = reader.nextInt()
                            else -> reader.skipValue()
                        }
                        reader.endObject()
                        if (from.isNotBlank() && to.isNotBlank()) {
                            edges += CampusMapEdge("vision_samples", from, to, steps, cut)
                        }
                    }
                    reader.endArray()
                    // route_edges precedes the large samples array in the exported bundle.
                    break
                }
                edges
            }
        }
}
