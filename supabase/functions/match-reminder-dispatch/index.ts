// Supabase Edge Function: match-reminder-dispatch
// Server-side scheduled reminder lookup using SUPABASE_SERVICE_ROLE_KEY on the server only.

import { createClient } from "https://esm.sh/@supabase/supabase-js@2";

Deno.serve(async (req: Request) => {
  if (req.method !== "POST") {
    return new Response(JSON.stringify({ error: "Method not allowed" }), { status: 405 });
  }

  const supabaseUrl = Deno.env.get("SUPABASE_URL") ?? "";
  const serviceRoleKey = Deno.env.get("SUPABASE_SERVICE_ROLE_KEY") ?? "";
  const cronSecret = Deno.env.get("CRON_DISPATCH_SECRET") ?? "";
  const callerSecret = req.headers.get("x-cron-secret") ?? "";

  if (!supabaseUrl || !serviceRoleKey || !cronSecret || callerSecret !== cronSecret) {
    return new Response(JSON.stringify({ error: "Forbidden" }), { status: 403 });
  }

  const client = createClient(supabaseUrl, serviceRoleKey);
  const nowIso = new Date().toISOString();
  const windowEndIso = new Date(Date.now() + 20 * 60_000).toISOString();

  const { data: upcoming, error } = await client
    .from("match_notifications")
    .select("id, match_id, notify_minutes_before, matches!inner(kickoff_utc, status)")
    .eq("is_enabled", true)
    .is("last_sent_at", null)
    .gte("matches.kickoff_utc", nowIso)
    .lte("matches.kickoff_utc", windowEndIso);

  if (error) {
    return new Response(JSON.stringify({ error: error.message }), { status: 500 });
  }

  return new Response(JSON.stringify({ pendingReminders: upcoming?.length ?? 0 }), {
    headers: { "Content-Type": "application/json" },
  });
});
