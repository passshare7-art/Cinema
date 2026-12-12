import "jsr:@supabase/functions-js/edge-runtime.d.ts";
import { createClient } from "https://esm.sh/@supabase/supabase-js@2.45.4";

const corsHeaders = {
  "Access-Control-Allow-Origin": "*",
  "Access-Control-Allow-Headers": "authorization, x-client-info, apikey, content-type",
  "Access-Control-Allow-Methods": "POST, OPTIONS",
};

const tmdbCache = new Map<string,{until:number,payload:unknown}>();
async function cachedTmdbFetch(url:string,init?:RequestInit):Promise<Response>{
 const parsed=new URL(url);parsed.searchParams.delete("api_key");
 const cacheKey=parsed.toString();
 const saved=tmdbCache.get(cacheKey);
 if(saved && saved.until>Date.now())return new Response(JSON.stringify(saved.payload),{headers:{"Content-Type":"application/json"}});
 const response=await fetch(url,{...init,signal:AbortSignal.timeout(12000)});
 if(response.ok){try{const payload=await response.clone().json();if(tmdbCache.size>=128){const oldest=tmdbCache.keys().next().value;if(oldest!==undefined)tmdbCache.delete(oldest)}tmdbCache.set(cacheKey,{until:Date.now()+300000,payload});}catch(_){}}
 return response;
}

Deno.serve(async (req: Request) => {
  if (req.method === "OPTIONS") return new Response("ok", { headers: corsHeaders });
  if (req.method !== "POST") return json({ error: "Method not allowed" }, 405);

  try {
    const authHeader = req.headers.get("Authorization");
    if (!authHeader) return json({ error: "Sign in to use TMDB search." }, 401);

    const supabase = createClient(
      Deno.env.get("SUPABASE_URL")!,
      Deno.env.get("SUPABASE_ANON_KEY")!,
      {
        global: { headers: { Authorization: authHeader } },
        auth: { persistSession: false, autoRefreshToken: false },
      },
    );

    const { data: userData, error: userError } = await supabase.auth.getUser();
    if (userError || !userData.user) return json({ error: "Your session has expired. Sign in again." }, 401);

    const { data: settings, error: settingsError } = await supabase
      .from("tmdb_settings")
      .select("api_key")
      .eq("user_id", userData.user.id)
      .maybeSingle();

    if (settingsError) return json({ error: "Could not load TMDB settings." }, 500);
    const personalKey = String(settings?.api_key || "").trim();
    const sharedKey = String(Deno.env.get("TMDB_API_KEY") || "").trim();
    const selectedKey = personalKey || sharedKey;
    if (!selectedKey) return json({ error: "Movie services are not configured yet. Contact the app administrator or use a personal key in Advanced settings." }, 503);
    const server = createClient(Deno.env.get("SUPABASE_URL")!, Deno.env.get("SUPABASE_SERVICE_ROLE_KEY")!, {auth:{persistSession:false,autoRefreshToken:false}});
    const quota = await server.rpc("dct_tmdb_allow", {p_user:userData.user.id,p_cost:1});
    if (quota.error) return json({error:"Movie service temporarily unavailable."},503);
    if (quota.data !== true) return json({error:"Too many movie requests. Please try again later."},429);

    const body = await req.json().catch(() => ({}));
    const movieId = Number(body.movie_id);
    if (!Number.isSafeInteger(movieId) || movieId < 1 || movieId > 2147483647) return json({error:"Choose a movie first."},400);
    const params = new URLSearchParams({api_key:selectedKey,append_to_response:"credits,images",include_image_language:"en,null",language:"en-US"});
    const upstream = await cachedTmdbFetch(`https://api.themoviedb.org/3/movie/${movieId}?${params.toString()}`,{signal:AbortSignal.timeout(12000)});
    const payload = await upstream.json().catch(()=>({}));
    if (!upstream.ok) return json({error:"TMDB artwork could not be loaded."});
    if (payload.adult) return json({error:"Artwork unavailable."});
    const valid = (path:unknown) => typeof path === "string" && /^\/[a-zA-Z0-9_-]+\.(jpg|jpeg|png|webp)$/i.test(path);
    return json({
      title: String(payload.title || ""),
      posters: (payload.images?.posters || []).filter((x:any)=>valid(x.file_path)).slice(0,12).map((x:any)=>x.file_path),
      backdrops: (payload.images?.backdrops || []).filter((x:any)=>valid(x.file_path)).slice(0,12).map((x:any)=>x.file_path),
      cast: (payload.credits?.cast || []).filter((x:any)=>valid(x.profile_path)&&!x.adult).slice(0,20).map((x:any)=>({name:String(x.name||""),character:String(x.character||""),profile_path:x.profile_path}))
    });
  } catch (_error) {
    return json({ error: "Movie artwork is temporarily unavailable. Try again." }, 500);
  }
});

function json(data: unknown, status = 200) {
  return new Response(JSON.stringify(data), {
    status,
    headers: { ...corsHeaders, "Content-Type": "application/json" },
  });
}
