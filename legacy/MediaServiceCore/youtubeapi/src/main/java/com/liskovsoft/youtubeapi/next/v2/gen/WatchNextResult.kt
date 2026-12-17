package com.liskovsoft.youtubeapi.next.v2.gen

import com.liskovsoft.youtubeapi.common.models.gen.ItemWrapper
import com.liskovsoft.youtubeapi.common.models.gen.TextItem

internal data class WatchNextResult(
    val contents: Contents?,
    val transportControls: TransportControls?,
    val playerOverlays: PlayerOverlays?,
    val engagementPanels: List<EngagementPanel?>?,
    val frameworkUpdates: FrameworkUpdates?
) {
    data class Contents(
        val singleColumnWatchNextResults: SingleColumnWatchNextResults?
    ) {
        data class SingleColumnWatchNextResults(
            val pivot: Pivot?,
            val results: Results?,
            val autoplay: Autoplay?,
            val conversationBar: ConversationBar?,
            val playlist: Playlist?
        ) {
            data class Pivot(
                val pivot: NestedPivot?,
                val sectionListRenderer: NestedPivot?
            ) {
                data class NestedPivot(
                    val contents: List<Content?>?
                ) {
                    data class Content(
                        val shelfRenderer: ShelfRenderer?
                    )
                }
            }

            data class Results(
                val results: Results?
            ) {
                data class Results(
                    val contents: List<Content?>?
                ) {
                    data class Content(
                        val itemSectionRenderer: ItemSectionRenderer?
                    ) {
                        data class ItemSectionRenderer(
                            val contents: List<Content?>?
                        ) {
                            data class Content(
                                val videoMetadataRenderer: VideoMetadataRenderer?,
                                val musicWatchMetadataRenderer: VideoMetadataRenderer?
                            )
                        }
                    }
                }
            }

            data class Autoplay(
                val autoplay: Autoplay?
            ) {
                data class Autoplay(
                    val sets: List<Set?>?,
                    val replayVideoRenderer: ItemWrapper?
                ) {
                    data class Set(
                        val autoplayVideoRenderer: NextVideoRenderer?,
                        val nextVideoRenderer: NextVideoRenderer?
                    )
                }
            }

            data class ConversationBar(
                val liveChatRenderer: LiveChatRenderer?
            ) {
                data class LiveChatRenderer(
                    val continuations: List<ContinuationItem?>?
                )
            }

            data class Playlist(
                val playlist: PlaylistInfo?
            )
        }
    }

    data class TransportControls(
        val transportControlsRenderer: ButtonStateItem?
    )

    data class PlayerOverlays(
        val playerOverlayRenderer: PlayerOverlayRenderer?
    ) {
        data class PlayerOverlayRenderer(
            val decoratedPlayerBarRenderer: DecoratedPlayerBar?,
            val playerDisclosure: PlayerDisclosure?
        ) {
            /** MEETUBE: the notice over the picture at a video's start: paid promotion, or YouTube's AI label */
            data class PlayerDisclosure(
                val paidContentOverlayRenderer: Notice?
            ) {
                data class Notice(val text: TextItem?, val navigationEndpoint: Endpoint?)
                data class Endpoint(val showEngagementPanelEndpoint: Panel?)
                data class Panel(val engagementPanelExtras: Extras?)
                data class Extras(val sectionListEngagementPanelExtras: SectionExtras?)
                data class SectionExtras(val scrollToItemSectionIdentifier: String?)
            }

            data class DecoratedPlayerBar(
                val decoratedPlayerBarRenderer: DecoratedPlayerBarRenderer?
            ) {
                data class DecoratedPlayerBarRenderer(
                    val playerBar: PlayerBar?
                ) {
                    data class PlayerBar(
                        val multiMarkersPlayerBarRenderer: MultiMarkersPlayerBarRenderer?
                    ) {
                        data class MultiMarkersPlayerBarRenderer(
                            val markersMap: List<MapItem?>?
                        ) {
                            data class MapItem(
                                val key: String?,
                                val value: Value?
                            ) {
                                data class Value(
                                    val chapters: List<ChapterItemWrapper?>?,
                                    val heatmap: Heatmap?
                                )

                                /** MEETUBE: "most replayed". Sent to the mobile web client, not to the TV one */
                                data class Heatmap(val heatmapRenderer: HeatmapRenderer?)
                                data class HeatmapRenderer(val heatMarkers: List<HeatMarker?>?)
                                data class HeatMarker(val heatMarkerRenderer: HeatMarkerRenderer?)
                                data class HeatMarkerRenderer(val heatMarkerIntensityScoreNormalized: Float?)
                            }
                        }
                    }
                }
            }
        }
    }

    data class FrameworkUpdates(
        val entityBatchUpdate: EntityBatchUpdate?
    ) {
        data class EntityBatchUpdate(
            val mutations: List<Mutation?>?
        ) {
            data class Mutation(
                val payload: Payload?
            ) {
                data class Payload(
                    val macroMarkersListEntity: MacroMarkersListEntity?
                ) {
                    data class MacroMarkersListEntity(
                        val markersList: MarkersList?
                    ) {
                        data class MarkersList(
                            val markers: List<ChapterItemWrapper?>?,
                            val markerType: String?
                        )
                    }
                }
            }
        }
    }
}