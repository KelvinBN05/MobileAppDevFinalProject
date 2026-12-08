// Security rule tests: one or more cases per row of the rule plan.
// Run with:  cd firestore-tests && npm install && npm test
import { readFileSync } from 'node:fs';
import { after, before, beforeEach, describe, test } from 'node:test';
import {
  assertFails,
  assertSucceeds,
  initializeTestEnvironment,
} from '@firebase/rules-unit-testing';
import {
  arrayRemove,
  arrayUnion,
  collection,
  deleteDoc,
  doc,
  getDoc,
  getDocs,
  increment,
  serverTimestamp,
  setDoc,
  Timestamp,
  updateDoc,
  writeBatch,
} from 'firebase/firestore';

let env;

before(async () => {
  env = await initializeTestEnvironment({
    projectId: 'demo-crew',
    firestore: { rules: readFileSync(new URL('../firestore.rules', import.meta.url), 'utf8') },
  });
});
after(async () => env?.cleanup());
beforeEach(async () => env.clearFirestore());

const db = (uid) => env.authenticatedContext(uid).firestore();
const anonDb = () => env.unauthenticatedContext().firestore();
const WEEK = '2026-11-09';
const DAY = '2026-11-10';

/** Writes seed data with rules disabled. */
async function seed(fn) {
  await env.withSecurityRulesDisabled(async (ctx) => fn(ctx.firestore()));
}

async function seedUser(fs, uid, crewId = null, extra = {}) {
  await setDoc(doc(fs, 'users', uid), {
    displayName: uid, crewId, joinCode: null, createdAt: Timestamp.now(), ...extra,
  });
}

/** crew "c1" owned by members[0], code "ABC234". Also seeds the users. */
async function seedCrew(members, { code = 'ABC234', outsiders = [] } = {}) {
  await seed(async (fs) => {
    await setDoc(doc(fs, 'crews', 'c1'), {
      name: 'The Early Crew', ownerId: members[0], members, inviteCode: code, createdAt: Timestamp.now(),
    });
    await setDoc(doc(fs, 'inviteCodes', code), { crewId: 'c1' });
    for (const m of members) await seedUser(fs, m, 'c1');
    for (const o of outsiders) await seedUser(fs, o, null);
  });
}

// ------------------------------------------------------------------ users/{uid}
describe('users', () => {
  test('signed-out users cannot read anything', async () => {
    await seed((fs) => seedUser(fs, 'alice'));
    await assertFails(getDoc(doc(anonDb(), 'users', 'alice')));
  });

  test('create own profile with no crew', async () => {
    await assertSucceeds(setDoc(doc(db('alice'), 'users', 'alice'), {
      displayName: 'Alice', crewId: null, joinCode: null, createdAt: serverTimestamp(),
    }));
  });

  test('cannot create someone else\'s profile', async () => {
    await assertFails(setDoc(doc(db('alice'), 'users', 'bob'), {
      displayName: 'Bob', crewId: null, joinCode: null, createdAt: serverTimestamp(),
    }));
  });

  test('cannot create a profile that already claims a crew', async () => {
    await assertFails(setDoc(doc(db('alice'), 'users', 'alice'), {
      displayName: 'Alice', crewId: 'c1', joinCode: null, createdAt: serverTimestamp(),
    }));
  });

  test('read self and crew-mates, not strangers; never list', async () => {
    await seedCrew(['alice', 'bob'], { outsiders: ['eve'] });
    await assertSucceeds(getDoc(doc(db('alice'), 'users', 'alice')));
    await assertSucceeds(getDoc(doc(db('alice'), 'users', 'bob')));
    await assertFails(getDoc(doc(db('alice'), 'users', 'eve')));
    await assertFails(getDocs(collection(db('alice'), 'users')));
  });

  test('can rename self', async () => {
    await seed((fs) => seedUser(fs, 'alice'));
    await assertSucceeds(updateDoc(doc(db('alice'), 'users', 'alice'), { displayName: 'Ally' }));
  });

  test('cannot set crewId without being a member of that crew', async () => {
    await seedCrew(['bob'], { outsiders: ['alice'] });
    await assertFails(updateDoc(doc(db('alice'), 'users', 'alice'), { crewId: 'c1' }));
  });

  test('cannot clear crewId while still a member', async () => {
    await seedCrew(['alice', 'bob']);
    await assertFails(updateDoc(doc(db('bob'), 'users', 'bob'), { crewId: null }));
  });
});

// ------------------------------------------------------------------ meals / workouts / templates
describe('private logs', () => {
  const meal = (o = {}) => ({
    name: 'Greek yogurt', kcal: 100, protein: 17, carbs: 6, fat: 0, mealType: 'snack',
    servings: 1, shared: false, day: DAY, createdAt: serverTimestamp(), ...o,
  });
  const workout = (o = {}) => ({
    name: 'Upper body', exercises: [{ name: 'Bench press', sets: [] }], durationMin: 45,
    shared: true, day: DAY, createdAt: serverTimestamp(), ...o,
  });

  test('owner writes and reads own meal', async () => {
    await assertSucceeds(setDoc(doc(db('alice'), 'users/alice/meals/m1'), meal()));
    await assertSucceeds(getDoc(doc(db('alice'), 'users/alice/meals/m1')));
  });

  test('negative or out-of-range nutrition is rejected', async () => {
    await assertFails(setDoc(doc(db('alice'), 'users/alice/meals/m1'), meal({ kcal: -5 })));
    await assertFails(setDoc(doc(db('alice'), 'users/alice/meals/m2'), meal({ servings: 0 })));
    await assertFails(setDoc(doc(db('alice'), 'users/alice/meals/m3'), meal({ mealType: 'brunch' })));
  });

  test('others cannot read or write my logs', async () => {
    await seed((fs) => setDoc(doc(fs, 'users/alice/meals/m1'), { ...meal(), createdAt: Timestamp.now() }));
    await assertFails(getDoc(doc(db('bob'), 'users/alice/meals/m1')));
    await assertFails(setDoc(doc(db('bob'), 'users/alice/workouts/w1'), workout()));
  });

  test('workouts and templates are validated', async () => {
    await assertSucceeds(setDoc(doc(db('alice'), 'users/alice/workouts/w1'), workout()));
    await assertFails(setDoc(doc(db('alice'), 'users/alice/workouts/w2'), workout({ durationMin: -1 })));
    await assertSucceeds(setDoc(doc(db('alice'), 'users/alice/templates/t1'),
      { name: 'Upper body', exercises: [], createdAt: serverTimestamp() }));
    await assertFails(setDoc(doc(db('alice'), 'users/alice/templates/t2'),
      { name: '', exercises: [], createdAt: serverTimestamp() }));
  });
});

// ------------------------------------------------------------------ crews + inviteCodes
describe('crews', () => {
  function createCrewBatch(fs, uid, { crewId = 'c1', code = 'ABC234', members = [uid] } = {}) {
    const b = writeBatch(fs);
    b.set(doc(fs, 'crews', crewId), {
      name: 'The Early Crew', ownerId: uid, members, inviteCode: code, createdAt: serverTimestamp(),
    });
    b.set(doc(fs, 'inviteCodes', code), { crewId });
    b.update(doc(fs, 'users', uid), { crewId, joinCode: null });
    return b;
  }

  function joinBatch(fs, uid, code = 'ABC234') {
    const b = writeBatch(fs);
    b.update(doc(fs, 'users', uid), { joinCode: code, crewId: 'c1' });
    b.update(doc(fs, 'crews', 'c1'), { members: arrayUnion(uid) });
    return b;
  }

  test('create: owner is sole member, code + user updated atomically', async () => {
    await seed((fs) => seedUser(fs, 'alice'));
    await assertSucceeds(createCrewBatch(db('alice'), 'alice').commit());
  });

  test('create: cannot add other members up front', async () => {
    await seed((fs) => seedUser(fs, 'alice'));
    await assertFails(createCrewBatch(db('alice'), 'alice', { members: ['alice', 'bob'] }).commit());
  });

  test('create: cannot create while already in a crew', async () => {
    await seedCrew(['alice']);
    await assertFails(createCrewBatch(db('alice'), 'alice', { crewId: 'c2', code: 'XYZ789' }).commit());
  });

  test('read: members only', async () => {
    await seedCrew(['alice'], { outsiders: ['eve'] });
    await assertSucceeds(getDoc(doc(db('alice'), 'crews', 'c1')));
    await assertFails(getDoc(doc(db('eve'), 'crews', 'c1')));
    await assertFails(getDocs(collection(db('alice'), 'crews')));
  });

  test('join with a valid code', async () => {
    await seedCrew(['alice'], { outsiders: ['bob'] });
    await assertSucceeds(joinBatch(db('bob'), 'bob').commit());
  });

  test('join without the matching code fails', async () => {
    await seedCrew(['alice'], { outsiders: ['bob'] });
    await assertFails(joinBatch(db('bob'), 'bob', 'WRONG2').commit());
  });

  test('join cannot add someone else', async () => {
    await seedCrew(['alice'], { outsiders: ['bob', 'eve'] });
    const fs = db('bob');
    const b = writeBatch(fs);
    b.update(doc(fs, 'users', 'bob'), { joinCode: 'ABC234', crewId: 'c1' });
    b.update(doc(fs, 'crews', 'c1'), { members: arrayUnion('bob', 'eve') });
    await assertFails(b.commit());
  });

  test('join fails when the crew already has 10 members', async () => {
    const ten = Array.from({ length: 10 }, (_, i) => `m${i}`);
    await seedCrew(ten, { outsiders: ['bob'] });
    await assertFails(joinBatch(db('bob'), 'bob').commit());
  });

  test('member leaves', async () => {
    await seedCrew(['alice', 'bob']);
    const fs = db('bob');
    const b = writeBatch(fs);
    b.update(doc(fs, 'crews', 'c1'), { members: arrayRemove('bob') });
    b.update(doc(fs, 'users', 'bob'), { crewId: null, joinCode: null });
    await assertSucceeds(b.commit());
  });

  test('member cannot remove someone else', async () => {
    await seedCrew(['alice', 'bob', 'carol']);
    await assertFails(updateDoc(doc(db('bob'), 'crews', 'c1'), { members: arrayRemove('carol') }));
  });

  test('owner renames; non-owner cannot', async () => {
    await seedCrew(['alice', 'bob']);
    await assertSucceeds(updateDoc(doc(db('alice'), 'crews', 'c1'), { name: 'Night Owls' }));
    await assertFails(updateDoc(doc(db('bob'), 'crews', 'c1'), { name: 'Hijacked' }));
  });

  test('owner transfers ownership and leaves in one step', async () => {
    await seedCrew(['alice', 'bob']);
    const fs = db('alice');
    const b = writeBatch(fs);
    b.update(doc(fs, 'crews', 'c1'), { ownerId: 'bob', members: arrayRemove('alice') });
    b.update(doc(fs, 'users', 'alice'), { crewId: null, joinCode: null });
    await assertSucceeds(b.commit());
  });

  test('owner cannot transfer to a non-member', async () => {
    await seedCrew(['alice', 'bob']);
    await assertFails(updateDoc(doc(db('alice'), 'crews', 'c1'), { ownerId: 'eve' }));
  });

  test('delete only by the owner when alone', async () => {
    await seedCrew(['alice', 'bob']);
    await assertFails(deleteDoc(doc(db('alice'), 'crews', 'c1')));
    await env.clearFirestore();
    await seedCrew(['alice']);
    const fs = db('alice');
    const b = writeBatch(fs);
    b.delete(doc(fs, 'crews', 'c1'));
    b.update(doc(fs, 'users', 'alice'), { crewId: null, joinCode: null });
    await assertSucceeds(b.commit());
  });
});

describe('inviteCodes', () => {
  test('signed-in get only, no list', async () => {
    await seedCrew(['alice'], { outsiders: ['bob'] });
    await assertSucceeds(getDoc(doc(db('bob'), 'inviteCodes', 'ABC234')));
    await assertFails(getDocs(collection(db('bob'), 'inviteCodes')));
    await assertFails(getDoc(doc(anonDb(), 'inviteCodes', 'ABC234')));
  });

  test('codes are never overwritten', async () => {
    await seedCrew(['alice']);
    await assertFails(setDoc(doc(db('alice'), 'inviteCodes', 'ABC234'), { crewId: 'c1' }));
  });

  test('non-owner cannot create a code for a crew', async () => {
    await seedCrew(['alice', 'bob']);
    await assertFails(setDoc(doc(db('bob'), 'inviteCodes', 'NEW234'), { crewId: 'c1' }));
  });
});

// ------------------------------------------------------------------ posts + reactions
describe('posts', () => {
  async function seedWorkout(uid, id, shared) {
    await seed((fs) => setDoc(doc(fs, `users/${uid}/workouts/${id}`), {
      name: 'Upper body', exercises: [], durationMin: 45, shared, day: DAY, createdAt: Timestamp.now(),
    }));
  }
  const post = (authorId, sourceId, o = {}) => ({
    authorId, authorName: authorId, type: 'workout', sourceId,
    summary: 'Upper body · 45 min', day: DAY, createdAt: serverTimestamp(), ...o,
  });
  async function seedPost() {
    await seed((fs) => setDoc(doc(fs, 'crews/c1/posts/alice_w1'),
      { ...post('alice', 'w1'), createdAt: Timestamp.now() }));
  }

  test('member posts own shared log', async () => {
    await seedCrew(['alice', 'bob']);
    await seedWorkout('alice', 'w1', true);
    await assertSucceeds(setDoc(doc(db('alice'), 'crews/c1/posts/alice_w1'), post('alice', 'w1')));
  });

  test('log + post in the same batch', async () => {
    await seedCrew(['alice', 'bob']);
    const fs = db('alice');
    const b = writeBatch(fs);
    b.set(doc(fs, 'users/alice/workouts/w9'), {
      name: 'Legs', exercises: [], durationMin: 30, shared: true, day: DAY, createdAt: serverTimestamp(),
    });
    b.set(doc(fs, 'crews/c1/posts/alice_w9'), post('alice', 'w9'));
    await assertSucceeds(b.commit());
  });

  test('cannot post a private log', async () => {
    await seedCrew(['alice', 'bob']);
    await seedWorkout('alice', 'w1', false);
    await assertFails(setDoc(doc(db('alice'), 'crews/c1/posts/alice_w1'), post('alice', 'w1')));
  });

  test('cannot post as someone else', async () => {
    await seedCrew(['alice', 'bob']);
    await seedWorkout('alice', 'w1', true);
    await assertFails(setDoc(doc(db('bob'), 'crews/c1/posts/alice_w1'), post('alice', 'w1')));
  });

  test('non-members cannot post or read', async () => {
    await seedCrew(['alice'], { outsiders: ['eve'] });
    await seedWorkout('eve', 'w1', true);
    await assertFails(setDoc(doc(db('eve'), 'crews/c1/posts/eve_w1'), post('eve', 'w1')));
    await assertFails(getDocs(collection(db('eve'), 'crews/c1/posts')));
  });

  test('members read the feed', async () => {
    await seedCrew(['alice', 'bob']);
    await seedPost();
    await assertSucceeds(getDocs(collection(db('bob'), 'crews/c1/posts')));
  });

  test('author edits summary only, or deletes; others cannot', async () => {
    await seedCrew(['alice', 'bob']);
    await seedPost();
    await assertSucceeds(updateDoc(doc(db('alice'), 'crews/c1/posts/alice_w1'), { summary: 'Edited' }));
    await assertFails(updateDoc(doc(db('alice'), 'crews/c1/posts/alice_w1'), { authorName: 'Someone' }));
    await assertFails(updateDoc(doc(db('bob'), 'crews/c1/posts/alice_w1'), { summary: 'Nope' }));
    await assertFails(deleteDoc(doc(db('bob'), 'crews/c1/posts/alice_w1')));
    await assertSucceeds(deleteDoc(doc(db('alice'), 'crews/c1/posts/alice_w1')));
  });

  test('reactions: one per member (doc id = own uid), fixed emoji set, removable', async () => {
    await seedCrew(['alice', 'bob'], { outsiders: ['eve'] });
    await seedPost();
    const r = (fs, uid) => doc(fs, `crews/c1/posts/alice_w1/reactions/${uid}`);
    await assertSucceeds(setDoc(r(db('bob'), 'bob'), { emoji: 'fire', createdAt: serverTimestamp() }));
    await assertSucceeds(setDoc(r(db('bob'), 'bob'), { emoji: 'clap', createdAt: serverTimestamp() }));
    await assertFails(setDoc(r(db('bob'), 'alice'), { emoji: 'fire', createdAt: serverTimestamp() }));
    await assertFails(setDoc(r(db('alice'), 'alice'), { emoji: 'poop', createdAt: serverTimestamp() }));
    await assertFails(setDoc(r(db('eve'), 'eve'), { emoji: 'fire', createdAt: serverTimestamp() }));
    await assertSucceeds(getDocs(collection(db('alice'), 'crews/c1/posts/alice_w1/reactions')));
    await assertSucceeds(deleteDoc(r(db('bob'), 'bob')));
  });

  test('cannot react to a post that does not exist', async () => {
    await seedCrew(['alice', 'bob']);
    await assertFails(setDoc(doc(db('bob'), 'crews/c1/posts/missing/reactions/bob'),
      { emoji: 'fire', createdAt: serverTimestamp() }));
  });
});

// ------------------------------------------------------------------ weekly leaderboard
describe('weekly', () => {
  const row = (uid, o = {}) => ({
    uid, weekId: WEEK, workouts: increment(0), steps: 12000, updatedAt: serverTimestamp(), ...o,
  });

  test('member writes own row (create + increment)', async () => {
    await seedCrew(['alice', 'bob']);
    const ref = doc(db('alice'), `crews/c1/weekly/${WEEK}_alice`);
    await assertSucceeds(setDoc(ref, row('alice'), { merge: true }));
    await assertSucceeds(setDoc(ref, row('alice', { workouts: increment(1) }), { merge: true }));
  });

  test('cannot write another member\'s row', async () => {
    await seedCrew(['alice', 'bob']);
    await assertFails(setDoc(doc(db('alice'), `crews/c1/weekly/${WEEK}_bob`), row('bob')));
    await assertFails(setDoc(doc(db('alice'), `crews/c1/weekly/${WEEK}_bob`), row('alice')));
  });

  test('numbers are bounded', async () => {
    await seedCrew(['alice']);
    const ref = doc(db('alice'), `crews/c1/weekly/${WEEK}_alice`);
    await assertFails(setDoc(ref, row('alice', { steps: -1 })));
    await assertFails(setDoc(ref, row('alice', { steps: 5_000_000 })));
    await assertFails(setDoc(ref, row('alice', { workouts: 500 })));
  });

  test('members read the leaderboard; outsiders cannot', async () => {
    await seedCrew(['alice', 'bob'], { outsiders: ['eve'] });
    await assertSucceeds(getDocs(collection(db('bob'), 'crews/c1/weekly')));
    await assertFails(getDocs(collection(db('eve'), 'crews/c1/weekly')));
    await assertFails(setDoc(doc(db('eve'), `crews/c1/weekly/${WEEK}_eve`), row('eve')));
  });
});

// ------------------------------------------------------------------ default deny
describe('everything else', () => {
  test('unknown collections are denied', async () => {
    await assertFails(setDoc(doc(db('alice'), 'misc/x'), { a: 1 }));
    await assertFails(getDoc(doc(db('alice'), 'misc/x')));
  });
});
