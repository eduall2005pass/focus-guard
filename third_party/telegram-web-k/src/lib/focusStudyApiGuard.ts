// * Global discovery methods that the Focus Study build never sends. Searching
// * inside one chat (messages.search with a peer) is deliberately not listed.
// * Free of `window`, since the API manager runs inside a worker.
const EMPTY_MESSAGES = () => ({_: 'messages.messages', messages: [] as any[], chats: [] as any[], users: [] as any[], topics: [] as any[]});

const BLOCKED: {[method: string]: () => object} = {
  'contacts.search': () => ({_: 'contacts.found', my_results: [], results: [], chats: [], users: []}),
  'contacts.getSponsoredPeers': () => ({_: 'contacts.sponsoredPeersEmpty'}),
  'messages.searchGlobal': EMPTY_MESSAGES,
  'channels.searchPosts': EMPTY_MESSAGES,
  'messages.searchSentMedia': EMPTY_MESSAGES,
  'contacts.getTopPeers': () => ({_: 'contacts.topPeers', categories: [], chats: [], users: []}),
  'contacts.getLocated': () => ({_: 'updates', updates: [], users: [], chats: [], date: 0, seq: 0}),
  'channels.getChannelRecommendations': () => ({_: 'messages.chats', chats: []})
};

export function getFocusStudyBlockedResult(method: string, isFocusStudyBuild = !!import.meta.env.VITE_FOCUS_STUDY): object | undefined {
  return isFocusStudyBuild && Object.prototype.hasOwnProperty.call(BLOCKED, method) ? BLOCKED[method]() : undefined;
}
