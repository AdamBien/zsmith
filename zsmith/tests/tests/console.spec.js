// @ts-check
const { test, expect } = require('@playwright/test');

// The agent behind the console is stubbed in every test: `page.route` answers the chat and the
// act operation of the http BC, so the suite covers the console, not the agent.
// Spec: src/main/resources/META-INF/resources/console/package-info.md

const SESSION = 'X-Session-Id';

const prompt = page => page.getByLabel('Prompt');
const transcript = page => page.getByRole('log', { name: 'Transcript' });
const entries = page => transcript(page).getByRole('listitem');
const entry = (page, who, text) => entries(page).filter({ hasText: who }).filter({ hasText: text });
const busy = page => page.getByRole('status');

const openConsole = async (page) => {
  await page.goto('/');
  await expect(prompt(page)).toBeVisible();
};

const submit = async (page, input) => {
  await prompt(page).fill(input);
  await prompt(page).press('Enter');
};

/**
 * Stubs the agent. `answer` receives each call — its operation, text and session id — and
 * returns what `route.fulfill` takes, or nothing for a plain echo. Returns the calls received.
 */
const stubAgent = async (page, answer = () => undefined) => {
  const calls = [];
  await page.route(/\/(chat|act)$/, async (route) => {
    const request = route.request();
    const call = {
      operation: new URL(request.url()).pathname,
      method: request.method(),
      text: request.postData() ?? '',
      session: await request.headerValue(SESSION),
    };
    calls.push(call);
    const answered = await answer(call, calls.length);
    if (answered === 'abort') return route.abort();
    await route.fulfill({ status: 200, contentType: 'text/plain', body: `echo:${call.text}`, ...answered });
  });
  return calls;
};

/** An answer the test releases itself, to observe the console while a call is open. */
const held = () => {
  let release;
  const released = new Promise((resolve) => { release = resolve; });
  return { released, release };
};

test.describe('R1: Submit an input', () => {
  test('R1.1 — Enter in the prompt submits its text as one input', async ({ page }) => {
    const calls = await stubAgent(page);
    await openConsole(page);
    await submit(page, 'hello agent');
    await expect(entry(page, 'agent', 'echo:hello agent')).toBeVisible();
    expect(calls.map(call => call.text)).toEqual(['hello agent']);
  });

  test('R1.2 — a submitted input is added to the transcript as an entry of the person', async ({ page }) => {
    await stubAgent(page);
    await openConsole(page);
    await submit(page, 'hello agent');
    await expect(entries(page).first()).toContainText('you');
    await expect(entries(page).first()).toContainText('hello agent');
    await expect(entry(page, 'agent', 'echo:hello agent')).toBeVisible();
    await submit(page, '/help');
    await expect(entry(page, 'you', '/help')).toBeVisible();
  });

  test('R1.3 — a submitted input empties the prompt', async ({ page }) => {
    await stubAgent(page);
    await openConsole(page);
    await submit(page, 'hello agent');
    await expect(prompt(page)).toHaveValue('');
  });

  for (const blank of ['', '   ']) {
    test(`R1.4 — a blank input [${blank}] sends nothing and adds no entry`, async ({ page }) => {
      const calls = await stubAgent(page);
      await openConsole(page);
      await submit(page, blank);
      await submit(page, 'after the blank');
      await expect(entry(page, 'agent', 'echo:after the blank')).toBeVisible();
      await expect(entries(page)).toHaveCount(2);
      expect(calls.map(call => call.text)).toEqual(['after the blank']);
    });
  }

  test('R1.5 — the transcript scrolls to an added entry', async ({ page }) => {
    const long = Array.from({ length: 200 }, (_, line) => `line ${line}`).join('\n\n');
    await stubAgent(page, () => ({ body: long }));
    await openConsole(page);
    await submit(page, 'tell me a lot');
    await expect(entry(page, 'agent', 'line 199')).toBeVisible();
    await submit(page, '/bogus');
    await expect(entry(page, 'error', '/bogus')).toBeInViewport();
    await expect(entry(page, 'you', 'tell me a lot')).not.toBeInViewport();
  });

  test('R1.6 — the focus stays on the prompt', async ({ page }) => {
    await stubAgent(page);
    await openConsole(page);
    await expect(prompt(page)).toBeFocused();
    await submit(page, 'hello agent');
    await expect(entry(page, 'agent', 'echo:hello agent')).toBeVisible();
    await expect(prompt(page)).toBeFocused();
    await submit(page, '/help');
    await expect(entry(page, 'console', '/session')).toBeVisible();
    await expect(prompt(page)).toBeFocused();
  });

  test('R1.7 — an unknown command adds an error entry naming the input and /help, and sends nothing', async ({ page }) => {
    const calls = await stubAgent(page);
    await openConsole(page);
    await submit(page, '/bogus now');
    await expect(entry(page, 'error', '/bogus now')).toContainText('/help');
    expect(calls).toEqual([]);
  });
});

test.describe('R2: Send a message', () => {
  test('R2.1 — an input without a leading slash goes to the agent as a chat message', async ({ page }) => {
    const calls = await stubAgent(page);
    await openConsole(page);
    await submit(page, 'what is 6 times 7?');
    await expect(entry(page, 'agent', 'echo:')).toBeVisible();
    expect(calls).toEqual([expect.objectContaining({ operation: '/chat', method: 'POST', text: 'what is 6 times 7?' })]);
  });

  test('R2.2 — the agent\'s answer is added as an entry of the agent', async ({ page }) => {
    await stubAgent(page, () => ({ body: 'It is 42.' }));
    await openConsole(page);
    await submit(page, 'what is 6 times 7?');
    await expect(entries(page).nth(1)).toContainText('agent');
    await expect(entries(page).nth(1)).toContainText('It is 42.');
  });

  test('R2.3 — an open call shows a busy indication', async ({ page }) => {
    const { released, release } = held();
    await stubAgent(page, () => released);
    await openConsole(page);
    await expect(busy(page)).toHaveText('');
    await submit(page, 'take your time');
    await expect(busy(page)).toHaveText('The agent is working…');
    release();
  });

  test('R2.4 — an input submitted while a call is open sends nothing and stays in the prompt', async ({ page }) => {
    const { released, release } = held();
    const calls = await stubAgent(page, () => released);
    await openConsole(page);
    await submit(page, 'first');
    await expect(busy(page)).toHaveText('The agent is working…');
    await submit(page, 'second');
    await expect(prompt(page)).toHaveValue('second');
    release();
    await expect(entry(page, 'agent', 'echo:first')).toBeVisible();
    await expect(prompt(page)).toHaveValue('second');
    await expect(entries(page)).toHaveCount(2);
    expect(calls.map(call => call.text)).toEqual(['first']);
  });

  for (const outcome of [{ name: 'an answer', answer: {} }, { name: 'a failure', answer: { status: 500, body: 'boom' } }]) {
    test(`R2.5 — the busy indication goes when the call ends with ${outcome.name}`, async ({ page }) => {
      const { released, release } = held();
      await stubAgent(page, () => released.then(() => outcome.answer));
      await openConsole(page);
      await submit(page, 'take your time');
      await expect(busy(page)).toHaveText('The agent is working…');
      release();
      await expect(entries(page)).toHaveCount(2);
      await expect(busy(page)).toHaveText('');
    });
  }

  test('R2.6 — a failure adds an error entry with the status and the text of the failure', async ({ page }) => {
    await stubAgent(page, () => ({ status: 500, body: 'the model is overloaded' }));
    await openConsole(page);
    await submit(page, 'hello agent');
    await expect(entry(page, 'error', 'the model is overloaded')).toContainText('500');
  });

  test('R2.7 — an unreachable agent adds an error entry that says so', async ({ page }) => {
    await stubAgent(page, () => 'abort');
    await openConsole(page);
    await submit(page, 'hello agent');
    await expect(entry(page, 'error', 'The agent is unreachable.')).toBeVisible();
  });
});

test.describe('R3: Trigger an act', () => {
  test('R3.1 — /act asks the agent to act without a seed', async ({ page }) => {
    const calls = await stubAgent(page, () => ({ body: 'acted' }));
    await openConsole(page);
    await submit(page, '/act');
    await expect(entry(page, 'agent', 'acted')).toBeVisible();
    expect(calls).toEqual([expect.objectContaining({ operation: '/act', method: 'POST', text: '' })]);
  });

  test('R3.2 — /act followed by a text asks the agent to act with that text as the seed', async ({ page }) => {
    const calls = await stubAgent(page, () => ({ body: 'acted' }));
    await openConsole(page);
    await submit(page, '/act tidy up the notes');
    await expect(entry(page, 'agent', 'acted')).toBeVisible();
    expect(calls).toEqual([expect.objectContaining({ operation: '/act', text: 'tidy up the notes' })]);
  });

  test('R3.3 — the answer of an act is added as an entry of the agent', async ({ page }) => {
    await stubAgent(page, () => ({ body: 'The notes are tidy.' }));
    await openConsole(page);
    await submit(page, '/act');
    await expect(entries(page).nth(1)).toContainText('agent');
    await expect(entries(page).nth(1)).toContainText('The notes are tidy.');
  });
});

test.describe('R4: Keep one session', () => {
  const withSession = () => ({ headers: { [SESSION]: 'session-1' } });

  test('R4.1 — the first call carries no session id', async ({ page }) => {
    const calls = await stubAgent(page);
    await openConsole(page);
    await submit(page, 'hello agent');
    await expect(entry(page, 'agent', 'echo:hello agent')).toBeVisible();
    expect(calls[0].session).toBeNull();
  });

  test('R4.2 — every later call carries the session id the agent answered', async ({ page }) => {
    const calls = await stubAgent(page, withSession);
    await openConsole(page);
    await submit(page, 'first');
    await expect(entry(page, 'agent', 'echo:first')).toBeVisible();
    await submit(page, 'second');
    await expect(entry(page, 'agent', 'echo:second')).toBeVisible();
    await submit(page, '/act third');
    await expect(entry(page, 'agent', 'echo:third')).toBeVisible();
    expect(calls.map(call => call.session)).toEqual([null, 'session-1', 'session-1']);
  });

  test('R4.3 — /session shows the session id', async ({ page }) => {
    await stubAgent(page, withSession);
    await openConsole(page);
    await submit(page, 'hello agent');
    await expect(entry(page, 'agent', 'echo:hello agent')).toBeVisible();
    await submit(page, '/session');
    await expect(entry(page, 'console', 'session-1')).toBeVisible();
  });

  test('R4.4 — /session without a known session id states that no session is established', async ({ page }) => {
    await stubAgent(page);
    await openConsole(page);
    await submit(page, '/session');
    await expect(entry(page, 'console', 'No session is established')).toBeVisible();
  });

  test('R4.5 — /new forgets the session id', async ({ page }) => {
    const calls = await stubAgent(page, withSession);
    await openConsole(page);
    await submit(page, 'first');
    await expect(entry(page, 'agent', 'echo:first')).toBeVisible();
    await submit(page, '/new');
    await submit(page, 'fresh');
    await expect(entry(page, 'agent', 'echo:fresh')).toBeVisible();
    expect(calls.map(call => call.session)).toEqual([null, null]);
  });

  test('R4.6 — /new empties the transcript', async ({ page }) => {
    await stubAgent(page, withSession);
    await openConsole(page);
    await submit(page, 'first');
    await expect(entry(page, 'agent', 'echo:first')).toBeVisible();
    await submit(page, '/new');
    await expect(entries(page)).toHaveCount(0);
  });
});

test.describe('R5: Show help', () => {
  test('R5.1 — /help lists /act, /session, /new and /help, each with its meaning', async ({ page }) => {
    await stubAgent(page);
    await openConsole(page);
    await submit(page, '/help');
    const help = entries(page).filter({ hasText: 'console' }).last();
    for (const line of [/\/act \[seed\]\s+let the agent act/, /\/session\s+show the session id/,
      /\/new\s+forget the session and empty the transcript/, /\/help\s+show this list/]) {
      await expect(help).toContainText(line);
    }
  });
});

test.describe('R6: Recall an input', () => {
  const twoInputs = async (page) => {
    await stubAgent(page);
    await openConsole(page);
    await submit(page, 'one');
    await expect(entry(page, 'agent', 'echo:one')).toBeVisible();
    await submit(page, 'two');
    await expect(entry(page, 'agent', 'echo:two')).toBeVisible();
  };

  test('R6.1 — Arrow Up puts the input submitted before the shown one into the prompt', async ({ page }) => {
    await twoInputs(page);
    await prompt(page).press('ArrowUp');
    await expect(prompt(page)).toHaveValue('two');
    await prompt(page).press('ArrowUp');
    await expect(prompt(page)).toHaveValue('one');
  });

  test('R6.2 — Arrow Down puts the input submitted after the shown one into the prompt', async ({ page }) => {
    await twoInputs(page);
    await prompt(page).press('ArrowUp');
    await prompt(page).press('ArrowUp');
    await expect(prompt(page)).toHaveValue('one');
    await prompt(page).press('ArrowDown');
    await expect(prompt(page)).toHaveValue('two');
  });

  test('R6.3 — Arrow Down at the newest input empties the prompt', async ({ page }) => {
    await twoInputs(page);
    await prompt(page).press('ArrowUp');
    await expect(prompt(page)).toHaveValue('two');
    await prompt(page).press('ArrowDown');
    await expect(prompt(page)).toHaveValue('');
  });

  test('R6.4 — Arrow Up without an earlier input leaves the prompt unchanged', async ({ page }) => {
    await stubAgent(page);
    await openConsole(page);
    await prompt(page).fill('a draft');
    await prompt(page).press('ArrowUp');
    await expect(prompt(page)).toHaveValue('a draft');
    await submit(page, 'a draft');
    await expect(entry(page, 'agent', 'echo:a draft')).toBeVisible();
    await prompt(page).press('ArrowUp');
    await prompt(page).press('ArrowUp');
    await expect(prompt(page)).toHaveValue('a draft');
  });
});

test.describe('R7: Keep the conversation of a browser tab', () => {
  const conversation = async (page) => {
    const calls = await stubAgent(page, () => ({ headers: { [SESSION]: 'session-1' } }));
    await openConsole(page);
    await submit(page, 'remember me');
    await expect(entry(page, 'agent', 'echo:remember me')).toBeVisible();
    return calls;
  };

  test('R7.1 — a reload in the same tab shows the transcript as it was', async ({ page }) => {
    await conversation(page);
    await page.reload();
    await expect(entries(page)).toHaveCount(2);
    await expect(entries(page).first()).toContainText('remember me');
    await expect(entries(page).nth(1)).toContainText('echo:remember me');
  });

  test('R7.2 — a reload in the same tab continues with the same session id', async ({ page }) => {
    const calls = await conversation(page);
    await page.reload();
    await submit(page, 'still there?');
    await expect(entry(page, 'agent', 'echo:still there?')).toBeVisible();
    expect(calls.map(call => call.session)).toEqual([null, 'session-1']);
  });

  test('R7.3 — a reload in the same tab keeps the inputs to recall', async ({ page }) => {
    await conversation(page);
    await page.reload();
    await prompt(page).press('ArrowUp');
    await expect(prompt(page)).toHaveValue('remember me');
  });

  test('R7.4 — a new tab starts with an empty transcript and no session id', async ({ page, context }) => {
    await conversation(page);
    const tab = await context.newPage();
    const calls = await stubAgent(tab);
    await openConsole(tab);
    await expect(entries(tab)).toHaveCount(0);
    await submit(tab, 'hello from a new tab');
    await expect(entry(tab, 'agent', 'echo:hello from a new tab')).toBeVisible();
    expect(calls[0].session).toBeNull();
  });

  test('R7.5 — a reload while a call is open shows no busy indication and accepts the next input', async ({ page }) => {
    const { released, release } = held();
    const calls = await stubAgent(page, (call, count) => (count === 1 ? released : undefined));
    await openConsole(page);
    await submit(page, 'lost with the page');
    await expect(busy(page)).toHaveText('The agent is working…');
    await page.reload();
    await expect(entry(page, 'you', 'lost with the page')).toBeVisible();
    await expect(busy(page)).toHaveText('');
    await submit(page, 'next');
    await expect(entry(page, 'agent', 'echo:next')).toBeVisible();
    expect(calls.map(call => call.text)).toEqual(['lost with the page', 'next']);
    release();
  });
});

test.describe('R8: Render an answer', () => {
  const MARKDOWN = [
    '# Report',
    '',
    'A plain paragraph with **bold words**, *slanted words* and `inline code`.',
    '',
    '```java',
    'var answer = 6 * 7;',
    '```',
    '',
    '1. first step',
    '2. second step',
    '',
    '- a bullet',
    '- another bullet',
    '',
    'See the [zsmith repository](https://example.com/zsmith).',
    '',
    '> quoted words',
  ].join('\n');

  const answered = async (page, body) => {
    await stubAgent(page, () => ({ body }));
    await openConsole(page);
    await submit(page, 'report');
    return entries(page).filter({ hasText: 'agent' }).last();
  };

  const constructs = [
    { name: 'a heading', find: answer => answer.getByRole('heading', { name: 'Report' }) },
    { name: 'a paragraph', find: answer => answer.getByRole('paragraph').filter({ hasText: 'A plain paragraph with' }) },
    { name: 'bold', find: answer => answer.getByRole('strong').filter({ hasText: 'bold words' }) },
    { name: 'italic', find: answer => answer.getByRole('emphasis').filter({ hasText: 'slanted words' }) },
    { name: 'inline code', find: answer => answer.getByRole('code').filter({ hasText: 'inline code' }) },
    { name: 'a fenced code block', find: answer => answer.getByRole('code').filter({ hasText: 'var answer = 6 * 7;' }) },
    { name: 'an ordered list', find: answer => answer.getByRole('list').filter({ hasText: 'first step' }).getByRole('listitem').filter({ hasText: 'second step' }) },
    { name: 'an unordered list', find: answer => answer.getByRole('list').filter({ hasText: 'a bullet' }).getByRole('listitem').filter({ hasText: 'another bullet' }) },
    { name: 'a link', find: answer => answer.getByRole('link', { name: 'zsmith repository' }) },
    { name: 'a block quote', find: answer => answer.getByRole('blockquote').filter({ hasText: 'quoted words' }) },
  ];
  for (const construct of constructs) {
    test(`R8.1 — an agent's entry renders ${construct.name}`, async ({ page }) => {
      const answer = await answered(page, MARKDOWN);
      await expect(construct.find(answer)).toBeVisible();
      await expect(answer).not.toContainText('**');
      await expect(answer).not.toContainText('```');
      await expect(answer).not.toContainText('](');
    });
  }

  test('R8.2 — a link of an answer opens in a new browser tab', async ({ page, context }) => {
    await context.route('https://example.com/**', route => route.fulfill({ contentType: 'text/html', body: '<title>zsmith</title>' }));
    const answer = await answered(page, MARKDOWN);
    const opened = context.waitForEvent('page');
    await answer.getByRole('link', { name: 'zsmith repository' }).click();
    const tab = await opened;
    await expect(tab).toHaveURL('https://example.com/zsmith');
    await expect(page).toHaveURL(/\/$/);
    await expect(answer.getByRole('heading', { name: 'Report' })).toBeVisible();
  });

  test('R8.3 — markup in an answer is shown as text and never run', async ({ page }) => {
    const markup = '<img src="x" onerror="document.title=\'run\'"> <script>document.title = "run"</script> <b>loud</b>';
    const answer = await answered(page, markup);
    await expect(answer).toContainText('<script>document.title = "run"</script>');
    await expect(answer).toContainText('<b>loud</b>');
    await expect(answer.getByRole('img')).toHaveCount(0);
    await expect(page).toHaveTitle('zsmith console');
  });

  for (const address of ['javascript:document.title="run"', 'data:text/html,run', 'notes.txt']) {
    test(`R8.4 — a link to ${address} is shown as text`, async ({ page }) => {
      const answer = await answered(page, `Open [the notes](${address}) now.`);
      await expect(answer).toContainText(`[the notes](${address})`);
      await expect(answer.getByRole('link')).toHaveCount(0);
    });
  }

  test('R8.5 — an entry of the person and an error entry are shown as written', async ({ page }) => {
    await stubAgent(page, () => ({ status: 500, body: '**boom** in `code`' }));
    await openConsole(page);
    await submit(page, 'a **bold** claim with <b>markup</b>');
    await expect(entry(page, 'you', 'a **bold** claim with <b>markup</b>')).toBeVisible();
    await expect(entry(page, 'error', '**boom** in `code`')).toBeVisible();
    await expect(transcript(page).getByRole('strong')).toHaveCount(0);
    await expect(transcript(page).getByRole('code')).toHaveCount(0);
  });
});
