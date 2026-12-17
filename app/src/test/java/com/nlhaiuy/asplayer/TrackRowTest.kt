package com.nlhaiuy.asplayer

import com.nlhaiuy.asplayer.ui.TrackState
import com.nlhaiuy.asplayer.ui.trackStateOf
import org.junit.Assert.assertEquals
import org.junit.Test

class TrackRowTest {
    @Test fun playingWinsOverFinished() {
        assertEquals(TrackState.Playing, trackStateOf(playing = true, finished = true))
        assertEquals(TrackState.Playing, trackStateOf(playing = true, finished = false))
    }

    @Test fun finishedWhenNotPlaying() {
        assertEquals(TrackState.Finished, trackStateOf(playing = false, finished = true))
    }

    @Test fun normalOtherwise() {
        assertEquals(TrackState.Normal, trackStateOf(playing = false, finished = false))
    }
}
