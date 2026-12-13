// Exercise the repository's existing browser export with a synthetic Storage object.
// No real browser profile, WebView, database or network is opened.
import { readFileSync, writeFileSync } from 'node:fs'
import { runInNewContext } from 'node:vm'
import assert from 'node:assert/strict'

const html = readFileSync('../recovery.html','utf8')
const script = html.match(/<script>([\s\S]*?)<\/script>/)[1]
const photo = 'data:image/jpeg;base64,' + readFileSync('app/src/main/res/drawable-nodpi/launcher.jpg').toString('base64')
const row = {id: 111, title: 'Sample Cinema', date: '2026-12-10', price: 300, disc: 25, masterpiece: true, rating: 4.5}
const storage = {
  mt_movies_v2: [{...row, id: 123}],
  mt_movies_v3_guest: [row, {...row, id: 112}, {...row,id:113}],
  mt_movies_v3_guest_seed_deleted: {113:1},
  dct_memories_scrapbook_v2_guest: [
    {id:'first', title:'A story', movieId:111, coverIndex:0, photos:[{data:photo,caption:'Cinema'}]},
    {id:'second', story:'No screening attached', photos:[], collections:['Weekend']}
  ],
  'dct_spending_goal_v2_guest_m_2026-12': 900,
  dct_spending_goal_v2_guest_y_2026: 12000,
  dct_profile_avatar_v1_guest: {src:photo,label:'Synthetic profile'},
  dct_appearance_v1:'amoled',
  unrelated_example:'not-for-export'
}
const names = Object.keys(storage)
const nodes = new Map()
let result
const document = {
  getElementById(id) {
    if (!nodes.has(id)) nodes.set(id,{addEventListener(type, handler){this[type] = handler}})
    return nodes.get(id)
  }
}
runInNewContext(script, {
  localStorage: {
    length: names.length, key: i=>names[i],
    getItem: k=>typeof storage[k]==='string'?storage[k]:JSON.stringify(storage[k])
  },
  location: {origin:'https://example.invalid'}, document,
  navigator: {clipboard:{async writeText(value){result=value}}}
})
nodes.get('copy').click()
const doc = JSON.parse(result)
assert.equal(doc.app,'dct-cinema-local-recovery')
assert.equal(doc.keys.unrelated_example,undefined)
doc.createdAt = '2026-12-12T00:00:00Z'
const path = 'app/src/test/resources/recovery.json'
const normalized = JSON.stringify(doc,null,2)+'\n'
if (process.argv.includes('--generate')) writeFileSync(path,normalized)
assert.ok(readFileSync(path,'utf8') === normalized, 'Browser fixture differs from the recovery page export')
console.log('Browser recovery export matches the synthetic Android fixture')
