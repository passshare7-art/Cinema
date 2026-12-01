import "jsr:@supabase/functions-js/edge-runtime.d.ts";

const corsHeaders = {
  "Access-Control-Allow-Origin": "*",
  "Access-Control-Allow-Headers": "authorization, x-client-info, apikey, content-type",
  "Access-Control-Allow-Methods": "POST, OPTIONS",
};

Deno.serve(async (req: Request) => {
  if (req.method === "OPTIONS") {
    return new Response("ok", { headers: corsHeaders });
  }

  if (req.method !== "POST") {
    return Response.json({ error: "Method not allowed" }, {
      status: 405,
      headers: corsHeaders,
    });
  }

  const apiKey = Deno.env.get("TMDB_API_KEY");
  if (!apiKey) {
    return Response.json({ error: "Movie catalogue is temporarily unavailable" }, {
      status: 503,
      headers: corsHeaders,
    });
  }

  let body: { query?: unknown; year?: unknown } = {};
  try {
    body = await req.json();
  } catch {
    return Response.json({ error: "Invalid request body" }, {
      status: 400,
      headers: corsHeaders,
    });
  }

  const query = typeof body.query === "string" ? body.query.trim() : "";
  if (query.length < 2 || query.length > 100) {
    return Response.json({ error: "Search text must be between 2 and 100 characters" }, {
      status: 400,
      headers: corsHeaders,
    });
  }

  const url = new URL("https://api.themoviedb.org/3/search/movie");
  url.searchParams.set("query", query);
  url.searchParams.set("include_adult", "false");

  if (Number.isInteger(body.year) && Number(body.year) >= 1870 && Number(body.year) <= 2100) {
    url.searchParams.set("primary_release_year", String(body.year));
  }

  try {
    const upstream = await fetch(url, {
      headers: { Authorization: `Bearer ${apiKey}`, Accept: "application/json" },
    });
    const payload = await upstream.json();

    if (!upstream.ok) {
      return Response.json({ error: "Movie catalogue request failed" }, {
        status: upstream.status === 429 ? 429 : 502,
        headers: corsHeaders,
      });
    }

    return Response.json({
      results: Array.isArray(payload.results) ? payload.results.slice(0, 8) : [],
    }, { headers: { ...corsHeaders, "Cache-Control": "public, max-age=60" } });
  } catch {
    return Response.json({ error: "Could not reach the movie catalogue" }, {
      status: 502,
      headers: corsHeaders,
    });
  }
});
