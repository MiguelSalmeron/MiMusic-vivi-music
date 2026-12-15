package com.music.vivi.mimusic.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BetaReleaseParserTest {
    @Test
    fun parsesTargetCommitishAndAssetDigest() {
        val json = """
            {
              "tag_name": "beta-latest",
              "target_commitish": "abcdef0123456789abcdef0123456789abcdef01",
              "published_at": "2026-12-14T18:00:00Z",
              "body": "Rolling. Commit: ignored-when-target-is-sha",
              "assets": [
                {
                  "name": "mimusic-beta.apk",
                  "browser_download_url": "https://github.com/MiguelSalmeron/MiMusic-vivi-music/releases/download/beta-latest/mimusic-beta.apk",
                  "digest": "sha256:0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef",
                  "size": 12345
                }
              ]
            }
        """.trimIndent()

        val r = BetaReleaseParser.parse(json)
        assertEquals("beta-latest", r.tag)
        assertEquals("abcdef0123456789abcdef0123456789abcdef01", r.commitSha)
        assertEquals(1_797_271_200_000L, r.publishedAtMs)
        assertNotNull(r.apk)
        assertEquals("mimusic-beta.apk", r.apk!!.name)
        assertTrue(r.apk!!.digest!!.startsWith("sha256:"))
    }

    @Test
    fun fallsBackToBodyCommitWhenTargetIsBranch() {
        val json = """
            {
              "tag_name": "beta-latest",
              "target_commitish": "main",
              "published_at": "2026-12-14T18:00:00Z",
              "body": "Rolling universalGms debug APK. Commit: deadbeefcafebabe",
              "assets": []
            }
        """.trimIndent()
        val r = BetaReleaseParser.parse(json)
        assertEquals("deadbeefcafebabe", r.commitSha)
        assertNull(r.apk)
    }

    @Test
    fun normalizeDigest() {
        assertEquals(
            "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef",
            BetaUpdateInstaller.normalizeSha256(
                "sha256:0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef",
            ),
        )
        assertNull(BetaUpdateInstaller.normalizeSha256("md5:abc"))
    }
}
