import {describe, expect, test} from 'vitest';
import {getFocusStudyBlockedResult} from '@lib/focusStudyApiGuard';

describe('Focus Study API search guard', () => {
  test('answers global discovery methods with empty results', () => {
    for(const method of ['contacts.search', 'contacts.getSponsoredPeers', 'messages.searchSentMedia', 'contacts.getTopPeers', 'contacts.getLocated', 'messages.searchGlobal', 'channels.searchPosts', 'channels.getChannelRecommendations']) {
      expect(getFocusStudyBlockedResult(method, true)).toBeDefined();
    }
  });

  test('lets in-group search and history through', () => {
    expect(getFocusStudyBlockedResult('messages.search', true)).toBeUndefined();
    expect(getFocusStudyBlockedResult('messages.getHistory', true)).toBeUndefined();
  });

  test('blocks nothing in the normal Web K build', () => {
    expect(getFocusStudyBlockedResult('contacts.search', false)).toBeUndefined();
    expect(getFocusStudyBlockedResult('messages.searchGlobal', false)).toBeUndefined();
  });
});
