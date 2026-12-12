const DctVaultCrypto=(()=>{
 const enc=new TextEncoder(),dec=new TextDecoder();
 const bytes=n=>crypto.getRandomValues(new Uint8Array(n));
 const b64=a=>btoa(String.fromCharCode(...new Uint8Array(a)));
 const un=s=>Uint8Array.from(atob(s),c=>c.charCodeAt(0));
 const aes=raw=>crypto.subtle.importKey('raw',raw,{name:'AES-GCM'},false,['encrypt','decrypt']);
 async function derive(password,salt){const base=await crypto.subtle.importKey('raw',enc.encode(password),'PBKDF2',false,['deriveKey']);return crypto.subtle.deriveKey({name:'PBKDF2',hash:'SHA-256',salt:un(salt),iterations:600000},base,{name:'AES-GCM',length:256},false,['encrypt','decrypt'])}
 async function seal(key,raw,aad){const iv=bytes(12),ct=await crypto.subtle.encrypt({name:'AES-GCM',iv,additionalData:enc.encode(aad)},key,raw);return {v:1,iv:b64(iv),ct:b64(ct)}}
 async function open(key,p,aad){if(!p||p.v!==1||un(p.iv).length!==12)throw Error('Invalid encrypted data');return new Uint8Array(await crypto.subtle.decrypt({name:'AES-GCM',iv:un(p.iv),additionalData:enc.encode(aad)},key,un(p.ct)))}
 async function create(owner,password){if(password.length<8)throw Error('Use at least 8 characters');const raw=bytes(32),recovery=Array.from(bytes(24),b=>b.toString(16).padStart(2,'0')).join(''),salt=b64(bytes(16)),rsalt=b64(bytes(16));try{const config={v:1,salt,rsalt,password:await seal(await derive(password,salt),raw,'dct-wrap-password:'+owner),recovery:await seal(await derive(recovery,rsalt),raw,'dct-wrap-recovery:'+owner)};return {config,recovery,key:await aes(raw)}}finally{raw.fill(0)}}
 async function unlock(owner,config,secret,recover=false,onRaw=null){if(!config||config.v!==1)throw Error('Unsupported vault');const raw=await open(await derive(recover?secret.replace(/\s|-/g,'').toLowerCase():secret,recover?config.rsalt:config.salt),recover?config.recovery:config.password,'dct-wrap-'+(recover?'recovery':'password')+':'+owner);try{if(onRaw)await onRaw(b64(raw));return await aes(raw)}finally{raw.fill(0)}}
 async function importDeviceKey(value){const raw=un(value);try{if(raw.length!==32)throw Error('Invalid device key');return await aes(raw)}finally{raw.fill(0)}}
 async function encrypt(key,owner,id,data){return seal(key,enc.encode(JSON.stringify(data)),'dct-card-v1:'+owner+':'+id)}
 async function decrypt(key,owner,id,payload){return JSON.parse(dec.decode(await open(key,payload,'dct-card-v1:'+owner+':'+id)))}
 return {create,unlock,encrypt,decrypt,importDeviceKey};
})();