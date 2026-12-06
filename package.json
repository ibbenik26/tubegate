export default async function handler(req, res) {
  if (req.method !== "POST") {
    return res.status(405).json({ error: "Method not allowed" });
  }

  const { action } = req.body || {}; // "unlock" or "lock"
  if (action !== "unlock" && action !== "lock") {
    return res.status(400).json({ error: "Invalid action. Use 'unlock' or 'lock'." });
  }

  const PROFILE_ID = process.env.NEXTDNS_PROFILE_ID;
  const API_KEY = process.env.NEXTDNS_API_KEY;

  if (!PROFILE_ID || !API_KEY) {
    return res.status(500).json({
      error: "Missing NEXTDNS_PROFILE_ID or NEXTDNS_API_KEY in Vercel Environment Variables."
    });
  }

  // active: true = YouTube BLOCKED in NextDNS | active: false = YouTube ALLOWED
  const active = action === "lock";

  try {
    const response = await fetch(
      `https://api.nextdns.io/profiles/${PROFILE_ID}/parentalControl/services/youtube`,
      {
        method: "PATCH",
        headers: {
          "X-Api-Key": API_KEY,
          "Content-Type": "application/json"
        },
        body: JSON.stringify({ active })
      }
    );

    if (!response.ok) {
      const details = await response.text();
      return res.status(response.status).json({ error: details });
    }

    return res.status(200).json({
      ok: true,
      status: active ? "locked" : "unlocked"
    });
  } catch (err) {
    return res.status(500).json({ error: err.message });
  }
}