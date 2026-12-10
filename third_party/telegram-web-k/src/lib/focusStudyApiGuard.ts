/**
 * Focus Guard: network-level kill switch for global search and discovery.
 *
 * Hiding search with CSS or DOM listeners (see TelegramWebKGuard.kt) can be bypassed by a timing gap
 * or a renamed class. This blocks the MTProto methods themselves, so a global search never reaches
 * Telegram's servers. In-chat search (messages.search with a peer) is not blocked.
 *
 * Active only in the bundled Focus Guard study build (TWEB_FOCUS_STUDY=1); the stock web client is unchanged.
 */

export const FOCUS_STUDY_BLOCKED_API_METHODS: ReadonlySet<string> = new Set([
  'contacts.search',                      // global search for people, channels and groups
  'messages.searchGlobal',                // global message search and hashtag search
  'channels.searchPosts',                 // public posts search
  'messages.searchSentMedia',             // global media search
  'contacts.getTopPeers',                 // suggested peers shown under search
  'contacts.getLocated',                  // people nearby
  'contacts.getSponsoredPeers',           // sponsored peers in search
  'channels.getChannelRecommendations'    // similar channels
]);

export function isFocusStudyBuild(): boolean {
  const flag = import.meta.env.VITE_FOCUS_STUDY as unknown;
  return flag === true || flag === 'true' || flag === '1';
}

export function isFocusStudyApiMethodBlocked(method: string, enabled: boolean = isFocusStudyBuild()): boolean {
  return enabled && FOCUS_STUDY_BLOCKED_API_METHODS.has(method);
}
