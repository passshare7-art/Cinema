package com.dctcinema.nativebeta

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DeviceVaultCryptoTest {
    @Test fun platformCryptoAuthenticatesOwnerAndCard(){
        val key=VaultCrypto.randomKey()
        val raw="""{"card_number":"SYNTHETIC-TEST","pin":"0000"}""".toByteArray()
        val aad="dct-card-v1:synthetic-owner:synthetic-card"
        try{
            val (iv,ct)=VaultCrypto.seal(key,raw,aad)
            val opened=VaultCrypto.open(key,iv,ct,aad)
            try{assertArrayEquals(raw,opened)}finally{opened.fill(0)}
            assertTrue(runCatching{VaultCrypto.open(key,iv,ct,"dct-card-v1:other-owner:synthetic-card")}.isFailure)
            val another=VaultCrypto.seal(key,raw,aad)
            assertNotEquals(iv,another.first)
        }finally{key.fill(0);raw.fill(0)}
    }
    @Test fun androidPbkdf2Works(){
        val salt=VaultCrypto.salt()
        val a=VaultCrypto.derive("Synthetic test password",salt)
        val b=VaultCrypto.derive("Synthetic test password",salt)
        try{assertEquals(32,a.size);assertArrayEquals(a,b)}finally{a.fill(0);b.fill(0)}
    }
}
