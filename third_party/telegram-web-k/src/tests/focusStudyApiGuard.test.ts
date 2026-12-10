import {describe, expect, test} from 'vitest';
import {FOCUS_STUDY_BLOCKED_API_METHODS, isFocusStudyApiMethodBlocked} from '@lib/focusStudyApiGuard';

describe('Focus Guard global search kill switch', () => {
  test('blocks every global search and discovery method in the study build', () => {
    for(const method of [
      'contacts.search',
      'messages.searchGlobal',
      'channels.searchPosts',
      'messages.searchSentMedia',
      'contacts.getTopPeers',
      'contacts.getLocated',
      'contacts.getSponsoredPeers',
      'channels.getChannelRecommendations'
    ]) {
      expect(FOCUS_STUDY_BLOCKED_API_METHODS.has(method)).toBe(true);
      expect(isFocusStudyApiMethodBlocked(method, true)).toBe(true);
    }
  });

  test('keeps in-chat search, history, username resolve and login working', () => {
    for(const method of [
      'messages.search',
      'messages.getHistory',
      'messages.getDialogs',
      'contacts.resolveUsername',
      'auth.sendCode',
      'auth.signIn',
      'upload.getFile'
    ]) {
      expect(isFocusStudyApiMethodBlocked(method, true)).toBe(false);
    }
  });

  test('does nothing outside the study build', () => {
    expect(isFocusStudyApiMethodBlocked('contacts.search', false)).toBe(false);
    expect(isFocusStudyApiMethodBlocked('messages.searchGlobal', false)).toBe(false);
  });
});
