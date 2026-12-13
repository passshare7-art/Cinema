package com.dctcinema.nativebeta
import org.junit.Test
import org.junit.Assert.*

class VaultCryptoTest{
    private val owner="00000000-0000-4000-8000-000000000001"
    @Test fun browserCompatibleFixture(){
        val key=VaultCrypto.derive("Test🔐Password","AAECAwQFBgcICQoLDA0ODw==")
        val raw=VaultCrypto.open(key,"AAECAwQFBgcICQoL","ulNGrGbkFWzJB0pHndbSWbUpxkooYMosOlAlidtUkxv8s2HZL+Nc4md5SNaMchek","dct-wrap-password:"+owner)
        assertArrayEquals(ByteArray(32){it.toByte()},raw)
        val plain=VaultCrypto.open(raw,"AAECAwQFBgcICQoL","PCC1ereBnXX4LPXuw8tCT8eTynvBSWxIGkvH9XQHIogjIZzPm+NvX1DqfUVmv6bFNfVeFECu0g==","dct-card-v1:"+owner+":test-card")
        assertEquals("""{"card_number":"DEMO1234","pin":"1234"}""",String(plain,Charsets.UTF_8))
        val pair=VaultCrypto.seal(raw,plain,"dct-card-v1:"+owner+":test-card")
        assertArrayEquals(plain,VaultCrypto.open(raw,pair.first,pair.second,"dct-card-v1:"+owner+":test-card"))
        assertTrue(runCatching{VaultCrypto.open(raw,pair.first,pair.second,"wrong-account")}.isFailure)
    }
}
