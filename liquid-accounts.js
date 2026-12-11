(function(){
"use strict";
window.dctAuthForm=function(panel,onSignedIn){
  var mode='signin',email='',name='';
  function draw(){
    if(mode==='verify'){
      panel.innerHTML='<div class="dct-auth-brand"><span class="dct-auth-emblem">✉</span><small>ONE LAST STEP</small><h2>Verify your email</h2><p>Open the confirmation link in your email to activate your cinema account.</p><p id="dct-verify-email" style="margin-top:12px;font-weight:700;overflow-wrap:anywhere"></p></div><button type="button" class="btn dct-auth-primary" id="dct-resend" style="width:100%">Resend verification email</button><p class="dct-auth-status" role="status" aria-live="polite" style="margin-top:12px"></p><div class="dct-auth-links"><button type="button" id="dct-verify-back">Back to sign in</button></div><p class="dct-auth-foot">Check your spam folder if the message is missing.</p>';
      panel.querySelector('#dct-verify-email').textContent=email;
      var resend=panel.querySelector('#dct-resend'),status=panel.querySelector('[role=status]');
      panel.querySelector('#dct-verify-back').onclick=function(){mode='signin';draw()};
      resend.onclick=async function(){resend.disabled=true;status.textContent='Requesting a new confirmation email…';try{var client=await sbInit();var r=await client.auth.resend({type:'signup',email:email,options:{emailRedirectTo:'https://passshare7-art.github.io/Cinema/'}});if(r.error)throw r.error;status.textContent='If confirmation is pending, a new email has been requested.'}catch(ex){status.textContent=ex.message||'Could not request another email.'}finally{setTimeout(function(){resend.disabled=false},60000)}};
      return;
    }
    var signup=mode==='signup',reset=mode==='reset';
    panel.innerHTML='<div class="dct-auth-brand"><span class="dct-auth-emblem">DT</span><small>YOUR CINEMA. YOUR STORY.</small><h2>'+(signup?'Start your cinema journey':reset?'Reset your password':'Welcome back')+'</h2><p>'+(signup?'A private home for every film you watch.':reset?'A secure link to recover your account.':'Every ticket. Every memory. All yours.')+'</p></div><form class="dct-auth-form">'+(signup?'<label for="dct-name">Your name</label><input id="dct-name" autocomplete="name" maxlength="80" required placeholder="Your name">':'')+'<label for="dct-email">Email address</label><input id="dct-email" type="email" autocomplete="email" required placeholder="you@example.com">'+(!reset?'<label for="dct-pass">Password</label><input id="dct-pass" type="password" autocomplete="'+(signup?'new-password':'current-password')+'" '+(signup?'minlength="8"':'')+' required placeholder="'+(signup?'At least 8 characters':'Your password')+'"><label class="dct-auth-check"><input type="checkbox" id="dct-show-pass"> Show password</label>':'')+'<button class="btn dct-auth-primary" type="submit">'+(signup?'Create account':reset?'Send recovery link':'Sign in')+'</button><p class="dct-auth-status" role="status" aria-live="polite"></p></form><div class="dct-auth-links">'+(mode==='signin'?'<button type="button" data-mode="reset">Forgot password?</button><button type="button" data-mode="signup">Create an account</button>':'<button type="button" data-mode="signin">Back to sign in</button>')+'</div><p class="dct-auth-foot">Private by design · DCT CINEMA</p>';
    var q=function(s){return panel.querySelector(s)},em=q('#dct-email'),nm=q('#dct-name'),pw=q('#dct-pass'),form=q('form'),status=q('[role=status]'),button=q('button[type=submit]');em.value=email;if(nm)nm.value=name;
    if(pw)q('#dct-show-pass').onchange=function(){pw.type=this.checked?'text':'password'};
    panel.querySelectorAll('[data-mode]').forEach(function(el){el.onclick=function(){email=em.value.trim();if(nm)name=nm.value.trim();mode=el.dataset.mode;draw()}});
    form.onsubmit=async function(e){
      e.preventDefault();email=em.value.trim();if(nm)name=nm.value.trim();button.disabled=true;panel.querySelectorAll('[data-mode]').forEach(function(el){el.disabled=true});status.textContent='Connecting securely…';
      try{var client=await sbInit(),r,redirect='https://passshare7-art.github.io/Cinema/';
      if(signup){r=await client.auth.signUp({email:email,password:pw.value,options:{data:{display_name:name},emailRedirectTo:redirect}});if(r.error)throw r.error;if(r.data.session){onSignedIn();return}mode='verify';draw()}
      else if(reset){r=await client.auth.resetPasswordForEmail(email,{redirectTo:redirect});if(r.error)throw r.error;status.textContent='If the account exists, a recovery email will be sent.'}
      else{r=await client.auth.signInWithPassword({email:email,password:pw.value});if(r.error)throw r.error;onSignedIn()}
      }catch(ex){if(ex.code==='email_not_confirmed'){mode='verify';draw()}else{status.textContent=ex.message||'Authentication failed. Please try again.'}}
      finally{button.disabled=false;panel.querySelectorAll('[data-mode]').forEach(function(el){el.disabled=false})}
    };
  }
  draw();
};
window.dctRecoveryDialog=function(){
  if(document.querySelector('.dct-recovery-modal'))return;
  var md=document.createElement('div');md.className='mod dct-recovery-modal';md.innerHTML='<div class="sheet"><div class="dct-auth-brand"><span class="dct-auth-emblem">DT</span><h2>Choose a new password</h2><p>Secure your cinema account.</p></div><form class="dct-auth-form"><label for="dct-new-password">New password</label><input id="dct-new-password" type="password" autocomplete="new-password" minlength="8" required><button class="btn dct-auth-primary" type="submit">Update password</button><p role="status" class="dct-auth-status"></p></form><button class="btn g" type="button" id="dct-recovery-cancel">Cancel and sign out</button></div>';document.body.appendChild(md);
  var form=md.querySelector('form'),btn=form.querySelector('button'),status=form.querySelector('[role=status]');md.querySelector('#dct-recovery-cancel').onclick=async function(){try{var r=await sb.auth.signOut();if(r.error)throw r.error;md.remove()}catch(ex){status.textContent=ex.message}};form.onsubmit=async function(e){e.preventDefault();btn.disabled=true;try{var r=await sb.auth.updateUser({password:md.querySelector('input').value});if(r.error)throw r.error;md.remove();toast('Password updated')}catch(ex){status.textContent=ex.message||'Could not update password'}finally{btn.disabled=false}};
};
sbInit().then(function(client){return client.auth.getSession()}).then(function(r){if(r.error)throw r.error;if(!r.data.session&&!sessionStorage.getItem('dct_welcome_seen')){sessionStorage.setItem('dct_welcome_seen','1');document.getElementById('st').click()}}).catch(function(){setSync('Cloud unavailable — retry sign-in')});
})();