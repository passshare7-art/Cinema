// Isolated synthetic interop harness. No app session, storage or network.
import { readFileSync, writeFileSync } from 'node:fs'
import { webcrypto } from 'node:crypto'
import { runInNewContext } from 'node:vm'
import assert from 'node:assert/strict'
const js = readFileSync('../gift-vault-crypto.js','utf8')
const vault = runInNewContext(js + '\nDctVaultCrypto', {
  crypto: webcrypto, TextEncoder, TextDecoder, btoa, atob, Uint8Array
})
const fixture = 'app/src/test/resources/vault.json'
if (process.argv.includes('--generate')) {
  const owner = '00000000-0000-4000-8000-000000000001'
  const id = '00000000-0000-4000-8000-000000000002'
  const password = 'Synthetic • 星 🍿'
  const data = { card_number: 'SYNTHETIC-ONLY', pin: null, label: 'Test', notes: '₹' }
  const { config, recovery, key } = await vault.create(owner, password)
  const payload = await vault.encrypt(key,owner,id,data)
  writeFileSync(fixture, JSON.stringify({ owner, id, password, data, config, recovery, payload }, null, 2)+'\n')
}
const x = JSON.parse(readFileSync(fixture))
for (const recover of [false, true]) {
  const key = await vault.unlock(x.owner,x.config,recover ? x.recovery : x.password,recover)
  const packet = process.argv.includes('--android')
    ? JSON.parse(readFileSync('app/build/android-synthetic-envelope.json')) : x.payload
  const decoded = await vault.decrypt(key,x.owner,x.id,packet)
  assert.deepEqual(JSON.parse(JSON.stringify(decoded)), x.data)
}
console.log('Synthetic vault verified in Web Crypto')
