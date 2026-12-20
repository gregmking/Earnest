package com.gregmking.earnest.data

import androidx.work.NetworkType
import androidx.work.WorkInfo
import com.gregmking.earnest.data.downloads.Connection
import com.gregmking.earnest.data.downloads.DownloadStatus
import com.gregmking.earnest.data.downloads.downloadStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DownloadStatusTest {
    @Test fun `only show known network constraints on pending work`() {
        fun pending(network: Connection, type: NetworkType = NetworkType.UNMETERED) =
            downloadStatus(WorkInfo.State.ENQUEUED, type, network)
        assertEquals(DownloadStatus.WaitingForNetwork, pending(Connection.Offline))
        assertEquals(DownloadStatus.WaitingForUnmetered, pending(Connection.Metered))
        assertEquals(DownloadStatus.Queued, pending(Connection.Metered, NetworkType.CONNECTED))
        assertEquals(DownloadStatus.Queued, pending(Connection.Unmetered))
        assertEquals(DownloadStatus.Queued, pending(Connection.Unknown))
    }

    @Test fun `work state takes priority over progress and connectivity`() {
        fun status(state: WorkInfo.State) = downloadStatus(state, NetworkType.UNMETERED, Connection.Offline)
        assertEquals(DownloadStatus.Queued, status(WorkInfo.State.BLOCKED))
        assertEquals(DownloadStatus.Running, status(WorkInfo.State.RUNNING))
        assertEquals(DownloadStatus.Failed, status(WorkInfo.State.FAILED))
        assertNull(status(WorkInfo.State.CANCELLED))
        assertNull(status(WorkInfo.State.SUCCEEDED))
    }
}
