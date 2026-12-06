// The architecture model of Venusta. index.html draws it; after every edit run
//   node docs/architecture/check.mjs
// The full field reference is in README.md, next to this file.
window.ARCH_MODEL = {
  name: 'Venusta',
  tier: 3,
  palette: 'amber',
  note: 'As built at 1.0.0 plus the Unreleased changes, except phone.ledger: it shows the accepted design of ADR 0010 (double-entry ledger), which is not built yet. The phone owns the ledger; the server and Nimbus AI are optional.',
  lanes: { left: 'People', right: 'Outside the system' },

  data: [
    { id: 'entry_form', name: 'Entry form', fields: { kind: 'enum', amount_minor: 'integer', account_id: 'uuid', category: 'string', date: 'date', note: 'text', group_id: 'uuid' } },
    { id: 'ledger_state', name: 'Ledger', note: 'The whole personal ledger as one encrypted aggregate. Planned: replaced by transaction rows (ADR 0010); kept until the migration matches.', fields: { accounts: 'json', transactions: 'json', loans: 'json', schedules: 'json', investments: 'json', groups: 'json', settings: 'json' } },
    { id: 'transaction', name: 'Transaction', fields: { id: 'uuid', date: 'date', description: 'text', postings: 'posting[]', rate: 'exchange_rate', version: 'integer' } },
    { id: 'posting', name: 'Posting', fields: { account_id: 'uuid', amount_minor: 'integer', currency: 'string' } },
    { id: 'record_change', name: 'Record change', note: 'Only the records that differ, before and after.', fields: { before: 'transaction', after: 'transaction' } },
    { id: 'period_total', name: 'Monthly total', fields: { account_id: 'uuid', month: 'date', movement_minor: 'integer', currency: 'string' } },
    { id: 'balance', name: 'Balance', fields: { account_id: 'uuid', amount_minor: 'integer', currency: 'string', as_of: 'date' } },
    { id: 'exchange_rate', name: 'Exchange rate', fields: { from: 'string', to: 'string', date: 'date', rate: 'number' } },
    { id: 'statement', name: 'Monthly statement', fields: { account_id: 'uuid', month: 'date', opening_minor: 'integer', postings: 'posting[]', closing_minor: 'integer' } },
    { id: 'balance_check', name: 'Balance check', fields: { account_id: 'uuid', date: 'date', amount_minor: 'integer' } },
    { id: 'check_result', name: 'Check result', fields: { check: 'balance_check', calculated_minor: 'integer', difference_minor: 'integer' } },
    { id: 'month_lock', name: 'Month lock', fields: { month: 'date', locked: 'boolean' } },
    { id: 'summary', name: 'Summary', fields: { overall_minor: 'integer', personal_minor: 'integer', spent_minor: 'integer', owed_minor: 'integer', due_payments: 'json' } },
    { id: 'reminder', name: 'Reminder', fields: { schedule_id: 'uuid', due_date: 'date', amount_minor: 'integer' } },
    { id: 'sync_change', name: 'Queued change', fields: { operation_id: 'uuid', entity_type: 'enum', entity_id: 'uuid', action: 'enum', scope_type: 'enum', scope_id: 'string', base_version: 'integer', payload: 'json' } },
    { id: 'held_change', name: 'Held change', fields: { change: 'sync_change', error_code: 'string' } },
    { id: 'push_request', name: 'Push batch', fields: { operations: 'sync_change[]' } },
    { id: 'push_result', name: 'Push result', fields: { operation_id: 'uuid', status: 'enum', server_version: 'integer', error_code: 'string' } },
    { id: 'pull_request', name: 'Pull request', fields: { cursor: 'integer', limit: 'integer' } },
    { id: 'change_page', name: 'Change page', fields: { changes: 'change_row[]', next_cursor: 'integer', has_more: 'boolean' } },
    { id: 'change_row', name: 'Change log row', fields: { server_seq: 'integer', operation_id: 'uuid', scope_type: 'enum', scope_id: 'uuid', entity_type: 'enum', entity_id: 'uuid', server_version: 'integer', payload: 'json' } },
    { id: 'credentials', name: 'Sign-in form', fields: { server_url: 'url', username: 'string', password: 'string', invite_code: 'string' } },
    { id: 'session_tokens', name: 'Session tokens', fields: { access_token: 'string', refresh_token: 'string', user_id: 'uuid' } },
    { id: 'user_account', name: 'User account', fields: { id: 'uuid', username: 'string', password_hash: 'string', status: 'enum' } },
    { id: 'invite', name: 'Invitation', fields: { code_hash: 'string', kind: 'enum', group_id: 'uuid', expires_at: 'timestamp', uses_left: 'integer' } },
    { id: 'api_error', name: 'API error', fields: { status: 'integer', code: 'string', message: 'text' } },
    { id: 'chat_turn', name: 'Chat turn', fields: { text: 'text', photo: 'bytes' } },
    { id: 'model_request', name: 'Model request', fields: { system_prompt: 'text', messages: 'json', tools: 'json', context: 'json' } },
    { id: 'model_reply', name: 'Model reply', fields: { type: 'enum', tool: 'string', arguments: 'json', text: 'text' } },
    { id: 'tool_call', name: 'Tool call', fields: { tool: 'string', arguments: 'json' } },
    { id: 'tool_result', name: 'Tool result', fields: { status: 'enum', facts: 'json', next: 'text' } },
    { id: 'change_card', name: 'Change card', fields: { id: 'uuid', action: 'enum', rows: 'json', command: 'json', expires_at: 'timestamp' } },
    { id: 'setting_change', name: 'Setting change', fields: { key: 'string', before: 'string', after: 'string' } },
    { id: 'undo_record', name: 'Undo record', fields: { label: 'string', records: 'json', setting: 'setting_change', undone: 'boolean' } },
    { id: 'chat_message', name: 'Chat message', fields: { id: 'uuid', role: 'enum', text: 'text', undo: 'undo_record' } },
    { id: 'invoice_text', name: 'Invoice reading', fields: { merchant: 'string', total_minor: 'integer', items: 'json', warnings: 'json' } },
    { id: 'backup_file', name: 'Backup file', note: 'A .venustabackup file.', fields: { header: 'string', salt: 'bytes', iv: 'bytes', ciphertext: 'bytes' } },
    { id: 'db_dump', name: 'Database dump', fields: { format: 'string', bytes: 'bytes' } },
    { id: 'server_backup', name: 'Server backup', fields: { file: 'path', sha256: 'string', created_at: 'timestamp' } },
    { id: 'owner_session', name: 'Owner session', fields: { cookie: 'string', expires_at: 'timestamp' } },
    { id: 'invite_form', name: 'Invitation form', fields: { phone_address: 'url', hours: 'integer', uses: 'integer' } },
    { id: 'model_file', name: 'Model file', fields: { name: 'string', path: 'path', size: 'integer' } }
  ],

  parts: [
    { id: 'person', kind: 'external', lane: 'left', name: 'Phone user', headline: 'Records money and asks questions',
      does: 'Uses Venusta on an Android phone. Owns the records on that phone.' },
    { id: 'owner', kind: 'external', lane: 'left', name: 'Server owner', headline: 'Runs the personal server',
      does: 'Runs the server on a computer, invites people, and keeps the backups.' },

    { id: 'app', kind: 'ui', lane: 'top', name: 'Venusta screens', headline: 'Home, Activity, Reports, Invest, Groups, Settings',
      does: 'What the phone user sees and taps.', code: 'android/app/src/main/java/com/venusta/app/ui/FinanceApp.kt',
      children: [
        { id: 'main', kind: 'group', name: 'Ledger screens', does: 'Add, edit and read records.',
          children: [
            { id: 'save', kind: 'event', name: 'Save entry', trigger: 'The user saves an entry, transfer, loan, schedule or group expense' },
            { id: 'home', kind: 'step', name: 'Home and Reports', in: 'summary', out: 'none', does: 'Shows Overall, Personal, Spent, Owed and the reports.' },
            { id: 'notice', kind: 'step', name: 'Message', in: 'api_error', out: 'none', does: 'Says why something did not go through and what to do.' },
            { id: 'notification', kind: 'step', name: 'Payment reminder', in: 'reminder', out: 'none', does: 'Reminds the user of a payment that is due.' },
            { id: 'check', kind: 'event', name: 'Enter a statement balance', trigger: 'The user enters the balance from a bank or lender statement' },
            { id: 'month', kind: 'event', name: 'Open a monthly statement', trigger: 'The user opens one account for one month' },
            { id: 'lock', kind: 'event', name: 'Lock a month', trigger: 'The user locks or unlocks a month' }
          ] },
        { id: 'chat', kind: 'group', name: 'Assistant chat', does: 'Talk to the assistant and confirm its changes.', code: 'android/app/src/main/java/com/venusta/app/ui/AssistantSheet.kt',
          children: [
            { id: 'ask', kind: 'event', name: 'Ask', trigger: 'The user sends a message or an invoice photo to the assistant' },
            { id: 'confirm', kind: 'event', name: 'Tap the card', trigger: 'The user taps Save, Change or Delete on a change card' },
            { id: 'undo', kind: 'event', name: 'Undo', trigger: 'The user taps Undo under a change' },
            { id: 'messages', kind: 'step', name: 'Messages', in: 'chat_message', out: 'none', does: 'Shows answers and what changed.' },
            { id: 'card', kind: 'step', name: 'Change card', in: 'change_card', out: 'none', does: 'Shows the change before it is made: before and after, row by row.' }
          ] },
        { id: 'settings', kind: 'group', name: 'Settings', does: 'Account, sync and backups.', code: 'android/app/src/main/java/com/venusta/app/ui/SettingsScreen.kt',
          children: [
            { id: 'sign_in', kind: 'event', name: 'Sign in', trigger: 'The user signs in with a username and password' },
            { id: 'register', kind: 'event', name: 'Create account', trigger: 'The user scans or types an invitation and creates an account' },
            { id: 'join', kind: 'event', name: 'Join group', trigger: 'The user scans or types a group invitation' },
            { id: 'save_backup', kind: 'event', name: 'Save backup', trigger: 'The user saves or shares an encrypted backup' },
            { id: 'restore', kind: 'event', name: 'Restore backup', trigger: 'The user picks a backup file and types its password' },
            { id: 'status', kind: 'step', name: 'Sync status', in: 'held_change', out: 'none', does: 'Shows Up to date, Offline, Attention or Signed out, and the number of waiting changes.' }
          ] }
      ] },

    { id: 'dash', kind: 'ui', lane: 'top', name: 'Owner dashboard', headline: 'In a browser on the server computer',
      does: 'What the server owner sees: users, invitations, models.', code: 'server/server/src/main/resources/dashboard/index.html',
      children: [
        { id: 'create_invite', kind: 'event', name: 'Create invitation', trigger: 'The owner creates an account invitation' },
        { id: 'get_model', kind: 'event', name: 'Download model', trigger: 'The owner downloads a model from the library' },
        { id: 'page', kind: 'step', name: 'Dashboard page', in: 'owner_session', out: 'none', does: 'Shows users, invitations, sessions and server AI.' },
        { id: 'qr', kind: 'step', name: 'Invitation QR', in: 'invite', out: 'none', does: 'Shows the one-use code and its QR code for a phone to scan.' },
        { id: 'notice', kind: 'step', name: 'Message', in: 'api_error', out: 'none', does: 'Says why an action did not go through.' }
      ] },

    { id: 'phone', kind: 'group', name: 'Venusta app', headline: 'Android, offline first', layer: 'core',
      does: 'Keeps the ledger on the phone, calculates every amount, and syncs when a server is set.',
      code: 'android/app',
      choice: 'Kotlin, Jetpack Compose and Room on Android 8.0 or later', why: 'One native app with an encrypted local database that works offline.',
      children: [
        { id: 'ledger', kind: 'group', name: 'Ledger', headline: 'Double-entry, one row per record',
          does: 'Turns each entry into balanced postings, saves only what changed, and keeps monthly totals for every account.',
          code: 'android/app/src/main/java/com/venusta/app/FinanceViewModel.kt',
          children: [
            { id: 'write', kind: 'group', name: 'Write', does: 'Checks one change, turns it into postings and saves the changed rows.',
              children: [
                { id: 'validate', kind: 'decision', name: 'Entry valid?', test: 'the amount, account, date and currency are valid',
                  code: 'android/app/src/main/java/com/venusta/app/FinanceViewModel.kt',
                  branches: { valid: 'phone.ledger.write.post', otherwise: 'app.main.notice (ui)' } },
                { id: 'post', kind: 'step', name: 'Build postings', in: 'entry_form', out: 'transaction',
                  does: 'Turns the entry into one transaction with two or more postings (docs/MONEY_MODEL.md, sections 6 to 10).',
                  rules: ['Each posting is a whole number of minor units in its account currency (ISO 4217)', 'Money that changes currency passes through the currency exchange accounts at the rate used'],
                  choice: 'Double-entry postings', why: 'One balance rule for every account kind; a bug that creates or loses money is caught at once.',
                  rejected: ['Separate balance rules for accounts, loans, groups and investments: each new kind needed its own special case'] },
                { id: 'balanced', kind: 'decision', name: 'Balanced?', test: 'the postings add up to zero in each currency',
                  branches: { balanced: 'phone.ledger.write.locked', otherwise: 'app.main.notice (ui)' } },
                { id: 'locked', kind: 'decision', name: 'Month open?', test: 'no date that the change touches is in a locked month',
                  branches: { open: 'phone.ledger.write.diff', otherwise: 'app.main.notice (ui)' } },
                { id: 'diff', kind: 'step', name: 'Find changed records', in: 'transaction', out: 'record_change',
                  does: 'Compares the records before and after the change by ID and lists only those that differ.',
                  rules: ['The saved rows must always rebuild the same ledger as in memory (tested)'] },
                { id: 'totals', kind: 'step', name: 'Update monthly totals', in: 'record_change', out: 'period_total',
                  does: 'Takes the old postings out of their account-months and adds the new ones.',
                  rules: ['An edit changes at most four account-months', 'A change to an account opening, an account name or the owner name rebuilds that account', 'At start, a full rebuild in the background checks the totals'] },
                { id: 'queue', kind: 'step', name: 'Queue for sync', in: 'record_change', out: 'sync_change',
                  does: 'Adds the change to the outbox, replacing an older queued change to the same record.',
                  rules: ['Each change has a new operation ID, so a resend is safe'],
                  code: 'android/app/src/main/java/com/venusta/app/data/FinanceRepository.kt' },
                { id: 'save', kind: 'step', name: 'Save changed rows', in: 'record_change', out: 'none',
                  does: 'Encrypts and writes only the changed records, their monthly totals, the outbox and the earlier versions, in one database transaction.',
                  rules: ['AES-GCM with a key kept in the Android Keystore, one row per record', 'Every edit and delete keeps the earlier version'],
                  failure: 'A failed write leaves every row as it was; an unreadable database locks the app and never resets the records.',
                  code: 'android/app/src/main/java/com/venusta/app/data/LocalCipher.kt' }
              ] },
            { id: 'read', kind: 'group', name: 'Read', does: 'Calculates balances from monthly totals and converts them to the home currency.',
              children: [
                { id: 'balances', kind: 'step', name: 'Balances', in: 'period_total', out: 'balance',
                  does: 'Opening plus the monthly totals before the month plus the postings in it up to the date.',
                  rules: ['Reads at most one total per account-month, so the time does not grow with the number of entries'] },
                { id: 'convert', kind: 'step', name: 'Convert to home currency', in: 'balance', out: 'summary',
                  does: 'Converts to the home currency and calculates Overall, Personal, Spent, Owed and due payments.',
                  rules: ['Balances at the rate of the report date; income and spending at the rate of their own date (IAS 21)'],
                  code: 'android/app/src/main/java/com/venusta/app/FinanceSummary.kt' },
                { id: 'statement', kind: 'step', name: 'Monthly statement', in: 'period_total', out: 'statement',
                  does: 'Shows one account for one month: balance before, the postings, balance after (Issue #34).' },
                { id: 'check', kind: 'step', name: 'Balance check', in: 'balance_check', out: 'check_result',
                  does: 'Compares a balance from a bank or lender statement with the calculated balance and shows the difference.',
                  rules: ['A balance check never changes a balance'] }
              ] },
            { id: 'lock', kind: 'step', name: 'Month lock', in: 'month_lock', out: 'none',
                  does: 'Saves which months are locked. A locked month refuses entries, edits and deletes dated in it.' },
            { id: 'migrate', kind: 'group', name: 'Move to the new model', does: 'Converts the ledger saved as one block into transactions and postings, once.',
              children: [
                { id: 'start', kind: 'event', name: 'First start after the update', trigger: 'The app starts and finds the ledger saved as one block' },
                { id: 'convert', kind: 'step', name: 'Convert records', in: 'ledger_state', out: 'transaction',
                  does: 'Turns every account, entry, loan, group entry and investment entry into transactions and postings.' },
                { id: 'match', kind: 'decision', name: 'Balances match?', test: 'every balance from the new rows equals the balance from the old block',
                  branches: { match: 'phone.ledger.migrate.retire', otherwise: 'phone.ledger.migrate.keep' } },
                { id: 'retire', kind: 'step', name: 'Use the new rows', in: 'transaction', out: 'none',
                  does: 'Saves the new rows and removes the old block in one database transaction.' },
                { id: 'keep', kind: 'step', name: 'Keep the old block', in: 'transaction', out: 'none',
                  does: 'Keeps using the old block and records which balances differ.', stops: 'Nothing is lost; the next version retries the conversion.' }
              ] },
            { id: 'remind', kind: 'group', name: 'Reminders', does: 'Finds payments that are due.',
              children: [
                { id: 'due', kind: 'event', name: 'Daily reminder check', trigger: 'The daily reminder work runs' },
                { id: 'find', kind: 'step', name: 'Find due payments', in: 'ledger_state', out: 'reminder',
                  does: 'Finds payments due in the next one or three days.', rules: ['Runs every 24 hours'],
                  code: 'android/app/src/main/java/com/venusta/app/PaymentReminderWorker.kt' }
              ] }
          ] },

        { id: 'assistant', kind: 'group', name: 'Assistant', headline: 'The model chooses tools; the app calculates',
          does: 'Answers questions from Finance tools and prepares changes for the user to confirm.',
          code: 'android/app/src/main/java/com/venusta/app/FinanceAssistantController.kt',
          children: [
            { id: 'turn', kind: 'group', name: 'Turn runner', does: 'Runs one turn: model, tools, model, answer.',
              code: 'android/app/src/main/java/com/venusta/app/AssistantTurnRunner.kt',
              children: [
                { id: 'context', kind: 'step', name: 'Build model request', in: ['chat_turn', 'tool_result'], out: 'model_request',
                  does: 'Adds the system prompt, recent messages, tool list and the last tool result.',
                  rules: ['1 to 10 tool calls per turn (setting)', 'Only the facts a tool returns go to the model, never the whole ledger'] },
                { id: 'route', kind: 'decision', name: 'Where to run?', test: 'the selected mode is On device',
                  choice: 'On device, Server or Automatic', why: 'Inference stays on devices the user trusts.',
                  branches: { 'on device': 'phone.assistant.turn.local', otherwise: 'phone.assistant.turn.remote' } },
                { id: 'local', kind: 'step', name: 'Ask Nimbus AI', in: 'model_request', out: 'model_reply',
                  does: 'Sends the request to Nimbus AI over its Binder interface.',
                  code: 'android/app/src/main/java/com/venusta/app/OnDeviceAi.kt' },
                { id: 'remote', kind: 'step', name: 'Ask the server AI', in: 'model_request', out: 'model_reply',
                  does: 'Sends the request to the personal server and reads the streamed answer.',
                  code: 'android/app/src/main/java/com/venusta/app/RemoteResponsesAi.kt' },
                { id: 'check', kind: 'decision', name: 'Reply usable?', test: 'the reply is a final answer',
                  does: 'Sends a wrong tool call back to the model with the exact mistake, in the same session.',
                  branches: { 'final answer': 'phone.assistant.turn.answer', 'valid tool call': 'phone.assistant.tools.kind', otherwise: 'phone.assistant.turn.context' } },
                { id: 'answer', kind: 'step', name: 'Write answer', in: 'model_reply', out: 'chat_message',
                  does: 'Saves the answer in the encrypted chat and shows it.' }
              ] },
            { id: 'tools', kind: 'group', name: 'Finance tools', does: 'Read facts, change settings, or prepare a change card.',
              code: 'android/app/src/main/java/com/venusta/app/FinanceAssistantTools.kt',
              children: [
                { id: 'kind', kind: 'decision', name: 'What does the tool do?', test: 'the tool only reads',
                  branches: { reads: 'phone.assistant.tools.read', 'changes a setting': 'phone.assistant.tools.allowed', otherwise: 'phone.assistant.tools.card' } },
                { id: 'read', kind: 'step', name: 'Read facts', in: 'tool_call', out: 'tool_result',
                  does: 'Calculates the answer from the ledger, the same way the screens do.' },
                { id: 'allowed', kind: 'decision', name: 'Setting allowed?', test: 'the setting is not sign-in, server, sync, backup, app lock or erase',
                  choice: 'Security settings stay with the user', why: 'An assistant mistake must not lock the user out or move data.',
                  branches: { allowed: 'phone.assistant.tools.setting', otherwise: 'phone.assistant.turn.context (error)' } },
                { id: 'setting', kind: 'step', name: 'Change setting', in: 'setting_change', out: 'undo_record',
                  does: 'Changes a basic setting at once and keeps the old value for Undo.' },
                { id: 'card', kind: 'step', name: 'Prepare card', in: 'tool_call', out: 'change_card',
                  does: 'Builds the add, edit or delete change and shows it on a card. Nothing changes yet.',
                  rules: ['An edit that changes nothing is refused'],
                  choice: 'Every ledger change waits for a tap', why: 'The owner asked for full access with each change confirmed.',
                  rejected: ['Read-only assistant: the owner asked for changes from chat and photos'],
                  code: 'android/app/src/main/java/com/venusta/app/AssistantChanges.kt' }
              ] },
            { id: 'confirm', kind: 'group', name: 'Confirm and Undo', does: 'Makes a confirmed change and can reverse it.',
              code: 'android/app/src/main/java/com/venusta/app/FinanceViewModel.kt',
              children: [
                { id: 'still_valid', kind: 'decision', name: 'Card still valid?', test: 'the accounts and records on the card still exist',
                  branches: { valid: 'phone.assistant.confirm.keep', otherwise: 'app.main.notice (ui)' } },
                { id: 'keep', kind: 'step', name: 'Keep the before copy', in: 'change_card', out: 'undo_record',
                  does: 'Keeps the records as they were, so Undo can put them back.', rules: ['Undo stays until the chat is cleared'] },
                { id: 'unchanged', kind: 'decision', name: 'Changed again since?', test: 'the record still matches the assistant change',
                  does: 'Stops Undo from overwriting a later change.',
                  branches: { unchanged: 'phone.assistant.confirm.restore', otherwise: 'app.main.notice (ui)' } },
                { id: 'restore', kind: 'step', name: 'Put back', in: 'undo_record', out: 'entry_form',
                  does: 'Turns the before copy into the change that restores it.' }
              ] }
          ] },

        { id: 'invoice', kind: 'group', name: 'Invoice reader', does: 'Reads an invoice photo on the phone and prepares an entry.',
          code: 'android/app/src/main/java/com/venusta/app/InvoiceIntelligence.kt',
          children: [
            { id: 'ocr', kind: 'step', name: 'Read text', in: 'chat_turn', out: 'invoice_text',
              does: 'Reads the photo with the bundled text recognizer, without a network.' },
            { id: 'agree', kind: 'decision', name: 'Totals agree?', test: 'the item totals equal the invoice total and there is no warning',
              branches: { agree: 'phone.assistant.tools.card', otherwise: 'app.chat.card (ui)' } }
          ] },

        { id: 'sync', kind: 'group', name: 'Sync client', headline: 'Outbox up, change log down',
          does: 'Sends queued changes and pulls changes from other phones.',
          code: 'android/app/src/main/java/com/venusta/app/sync/SyncManager.kt',
          children: [
            { id: 'up', kind: 'group', name: 'Push', does: 'Sends queued changes and handles the answer.',
              children: [
            { id: 'tick', kind: 'event', name: 'Sync time', stops: 'A queued change ends here; the sync journeys carry it to the server.', trigger: 'The app opens, returns to the foreground, a minute passes while open, a change is queued, or the user taps Sync now' },
            { id: 'lock', kind: 'decision', name: 'Sync free?', test: 'no other sync holds the lock and the user is signed in',
              branches: { free: 'phone.sync.up.batch', otherwise: 'app.settings.status (ui)' } },
            { id: 'batch', kind: 'step', name: 'Send a batch', in: 'sync_change', out: 'push_request',
              does: 'Sends queued changes in order, parents before children.',
              rules: ['At most 100 changes and 22,000,000 characters per batch', 'At most 20 rounds per sync', 'Connect timeout 8 s, read timeout 15 s'],
              failure: 'No network: changes stay queued and the status says Offline. Background work retries.' },
            { id: 'resolve', kind: 'decision', name: 'Server answer', test: 'every change was accepted',
              code: 'android/app/src/main/java/com/venusta/app/data/SyncResolution.kt',
              branches: { accepted: 'phone.sync.down.pull', 'stale version': 'phone.sync.up.rebase', otherwise: 'phone.sync.up.hold' } },
            { id: 'rebase', kind: 'step', name: 'Rebase', in: 'push_result', out: 'sync_change',
              does: 'Sets the change on top of the newer server copy and sends it again: the last writer wins.' },
            { id: 'hold', kind: 'step', name: 'Hold aside', in: 'push_result', out: 'held_change',
              does: 'Moves a refused change out of the queue, so it never blocks the others.' }
              ] },
            { id: 'down', kind: 'group', name: 'Pull', does: 'Downloads changes from other phones and group members.',
              children: [
            { id: 'pull', kind: 'step', name: 'Pull changes', in: 'pull_request', out: 'change_page',
              does: 'Asks for every change after the cursor, page by page.' },
            { id: 'merge', kind: 'decision', name: 'Queued here?', test: 'the record has no change still queued on this phone',
              does: 'A change still queued here wins until it is pushed.',
              branches: { 'not queued': 'phone.sync.down.apply', otherwise: 'phone.ledger.write.save' } },
            { id: 'apply', kind: 'step', name: 'Apply remote change', in: 'change_page', out: 'ledger_state',
              does: 'Merges the change into the ledger and moves the cursor.' }
              ] }
          ] },

        { id: 'account', kind: 'group', name: 'Account', does: 'Signs in and keeps the session.',
          code: 'android/app/src/main/java/com/venusta/app/sync/SessionStore.kt',
          children: [
            { id: 'send', kind: 'step', name: 'Send sign-in', in: 'credentials', out: 'credentials',
              does: 'Sends the username and password to the server address.', rules: ['HTTPS only; plain HTTP only to this computer in debug builds'] },
            { id: 'save', kind: 'step', name: 'Keep session', in: 'session_tokens', out: 'session_tokens',
              does: 'Encrypts the tokens and replaces the phone ledger with the account\'s records.' },
            { id: 'join', kind: 'step', name: 'Send group code', in: 'invite', out: 'invite', does: 'Sends a group invitation code to join that group only.' },
            { id: 'error', kind: 'step', name: 'Show sign-in error', in: 'api_error', out: 'api_error', does: 'Turns the server refusal into a message.' },
            { id: 'session', kind: 'store', name: 'Session', keeps: 'session_tokens', does: 'Keeps the encrypted tokens in private app storage.' }
          ] },

        { id: 'backup', kind: 'group', name: 'Backup', does: 'Writes and reads password-encrypted backup files.',
          code: 'android/app/src/main/java/com/venusta/app/data/BackupCrypto.kt',
          children: [
            { id: 'encrypt', kind: 'step', name: 'Encrypt', in: 'ledger_state', out: 'backup_file',
              does: 'Encrypts the ledger with the backup password.',
              rules: ['PBKDF2-HMAC-SHA256, 600,000 iterations, 32-byte salt', 'AES-GCM', 'Password of 12 or more characters'] },
            { id: 'decrypt', kind: 'step', name: 'Decrypt', in: 'backup_file', out: 'ledger_state',
              does: 'Decrypts a backup file; older Nimbus formats still restore.' },
            { id: 'password', kind: 'decision', name: 'Password right?', test: 'the file decrypts and its tag checks',
              branches: { right: 'phone.ledger.write.diff', otherwise: 'app.main.notice (ui)' } }
          ] },

        { id: 'db', kind: 'store', name: 'Encrypted database', headline: 'Room',
          keeps: ['ledger_state', 'transaction', 'posting', 'period_total', 'exchange_rate', 'month_lock', 'sync_change', 'held_change', 'chat_message', 'change_card', 'undo_record'],
          does: 'Keeps the ledger, the outbox and the chat on the phone, encrypted.',
          rules: ['Android automatic backup is off'],
          code: 'android/app/src/main/java/com/venusta/app/data/LocalDatabase.kt' }
      ] },

    { id: 'nimbus', kind: 'external', lane: 'right', name: 'Nimbus AI app', headline: 'On-device models',
      does: 'Runs a model on the phone for apps signed with the same key. A separate repository.' },
    { id: 'files', kind: 'external', lane: 'right', name: 'Phone storage and cloud drives',
      does: 'Keeps backup files: the phone, OneDrive, Google Drive or another app.' },
    { id: 'hosts', kind: 'external', lane: 'right', name: 'Model hosts', does: 'Serve model files for download.' },

    { id: 'server', kind: 'group', name: 'Personal server', headline: 'Docker on the owner\'s computer',
      does: 'Syncs records between phones, runs shared groups and server AI, and keeps backups.',
      code: 'server/docker-compose.yml',
      choice: 'Docker Compose on one computer', why: 'One command starts every part, with pinned images.',
      children: [
        { id: 'edge', kind: 'group', name: 'Tailscale sidecar', headline: 'Private HTTPS',
          does: 'Gives phones a private HTTPS address. No public port.',
          code: 'server/infrastructure/tailscale/serve.json',
          choice: 'Tailscale serve', why: 'Private HTTPS with a real certificate and no open router port.',
          rejected: ['Port forwarding: exposes the API to the internet', 'Tailscale Funnel: public'],
          children: [
            { id: 'tls', kind: 'step', name: 'End HTTPS', in: 'push_request', out: 'push_request', does: 'Ends HTTPS on port 443 inside the private network.' },
            { id: 'proxy', kind: 'step', name: 'Forward', in: 'push_request', out: 'push_request', does: 'Forwards the request to the API on the internal network.' }
          ] },

        { id: 'api', kind: 'group', name: 'Finance API', headline: 'Ktor, JDK 17',
          does: 'Accounts, sessions, sync, groups, invitations, the dashboard and the AI relay.',
          code: 'server/server/src/main/kotlin/com/venusta/server/Application.kt',
          rules: ['Listens on 127.0.0.1:8080 only', 'Bodies: 24 MB for sync push, 64 KB for every other route'],
          children: [
            { id: 'auth', kind: 'group', name: 'Sign-in', does: 'Checks passwords and invitations and issues tokens.',
              children: [
                { id: 'limit', kind: 'decision', name: 'Under rate limit?', test: 'the address and the username are under their limits',
                  code: 'server/server/src/main/kotlin/com/venusta/server/AbuseLimiter.kt',
                  rules: ['20 tries per 60 s per address', '8 tries per 300 s per username'],
                  branches: { 'sign-in under limit': 'server.api.auth.verify', 'sign-up under limit': 'server.api.auth.invite', otherwise: 'server.api.auth.refuse' } },
                { id: 'verify', kind: 'decision', name: 'Password right?', test: 'the Argon2id hash matches and the account is active',
                  does: 'An unknown username is checked against a dummy hash, so timing does not reveal it.',
                  choice: 'Argon2id, 3 iterations, 64 MiB', why: 'Slow to guess offline.',
                  branches: { right: 'server.api.auth.issue', otherwise: 'server.api.auth.refuse' } },
                { id: 'invite', kind: 'decision', name: 'Invitation valid?', test: 'the code is unused, not expired and the username is free',
                  branches: { valid: 'server.api.auth.create', otherwise: 'server.api.auth.refuse' } },
                { id: 'create', kind: 'step', name: 'Create account', in: 'credentials', out: 'user_account',
                  does: 'Creates the account and uses up the invitation.', rules: ['Password of 12 to 128 characters'] },
                { id: 'issue', kind: 'step', name: 'Issue tokens', in: 'user_account', out: 'session_tokens',
                  does: 'Starts a session for this phone.',
                  rules: ['Access token 15 minutes, refresh token 30 days', 'Only SHA-256 hashes of tokens are stored'] },
                { id: 'refuse', kind: 'step', name: 'Refuse', in: 'credentials', out: 'api_error', does: 'Answers 401 or 429 without saying which part was wrong.' }
              ] },
            { id: 'sync', kind: 'group', name: 'Sync', does: 'Applies pushed batches and serves pulls.',
              rules: ['180 sync requests per 60 s per session'],
              children: [
                { id: 'receive', kind: 'step', name: 'Read batch', in: 'push_request', out: 'sync_change',
                  does: 'Checks the session, then takes the change-log lock for one transaction.',
                  rules: ['At most 100 changes per push', 'A change with a known operation ID answers DUPLICATE'] },
                { id: 'scope', kind: 'decision', name: 'Allowed scope?', test: 'the change is the user\'s own, or the user is an active member of its group',
                  branches: { allowed: 'server.api.sync.version', otherwise: 'server.api.sync.outcome' } },
                { id: 'version', kind: 'decision', name: 'Base version current?', test: 'the change was made on the latest stored version',
                  branches: { current: 'server.api.sync.write', otherwise: 'server.api.sync.outcome' } },
                { id: 'write', kind: 'step', name: 'Write and log', in: 'sync_change', out: 'change_row',
                  does: 'Stores the record and appends it to the change log with the next sequence number.' },
                { id: 'outcome', kind: 'decision', name: 'All accepted?', test: 'every change in the batch was accepted',
                  choice: 'One batch, one transaction', why: 'A batch never half-applies.',
                  branches: { 'all accepted': 'server.api.sync.commit', otherwise: 'server.api.sync.rollback' } },
                { id: 'commit', kind: 'step', name: 'Commit', in: 'change_row', out: 'push_result', does: 'Commits and answers ACCEPTED for each change.' },
                { id: 'rollback', kind: 'step', name: 'Roll back', in: 'sync_change', out: 'push_result',
                  does: 'Rolls the batch back; the refused change says why, the others say BATCH_ROLLED_BACK.' },
                { id: 'read', kind: 'step', name: 'Read changes', in: 'pull_request', out: 'change_page',
                  does: 'Returns changes after the cursor that the user may see, in order.',
                  rules: ['200 per page by default, 1 to 500', 'At most 32 MB of payload per page'] }
              ] },
            { id: 'groups', kind: 'group', name: 'Groups', does: 'Group invitations and membership.',
              children: [
                { id: 'accept', kind: 'decision', name: 'Group code valid?', test: 'the code is unused, not expired, and its group is not deleted',
                  branches: { valid: 'server.api.groups.add', otherwise: 'server.api.groups.refuse' } },
                { id: 'add', kind: 'step', name: 'Add member', in: 'invite', out: 'user_account', does: 'Adds the user to that one group.', rules: ['Group codes last 1 to 168 hours'] },
                { id: 'refuse', kind: 'step', name: 'Refuse', in: 'invite', out: 'api_error', does: 'Answers why the code does not work.' }
              ] },
            { id: 'ai', kind: 'group', name: 'AI relay', does: 'Passes assistant turns to the inference engine. Stores none of them.',
              code: 'server/server/src/main/kotlin/com/venusta/server/InferenceRoutes.kt',
              children: [
                { id: 'ready', kind: 'decision', name: 'Model ready?', test: 'the selected model answers',
                  branches: { ready: 'server.api.ai.relay', otherwise: 'server.api.ai.unavailable' } },
                { id: 'relay', kind: 'step', name: 'Relay turn', in: 'model_request', out: 'model_request',
                  does: 'Sends the turn to the engine with server-side tools off.', rules: ['Prompt at most 32,000 characters', '1 to 8 sessions per user'] },
                { id: 'stream', kind: 'step', name: 'Stream answer', in: 'model_reply', out: 'model_reply',
                  does: 'Streams the answer back to the phone.', rules: ['A stream that stalls for 2 minutes ends with an error'] },
                { id: 'unavailable', kind: 'step', name: 'Say unavailable', in: 'model_request', out: 'api_error', does: 'Answers 503 INFERENCE_UNAVAILABLE.' }
              ] },
            { id: 'owner', kind: 'group', name: 'Dashboard API', does: 'Owner sign-in and invitations.',
              code: 'server/server/src/main/kotlin/com/venusta/server/Dashboard.kt',
              children: [
                { id: 'launch', kind: 'decision', name: 'Launch token valid?', test: 'the one-use launch token is unused and under 60 s old',
                  branches: { valid: 'server.api.owner.session', otherwise: 'dash.notice (ui)' } },
                { id: 'session', kind: 'step', name: 'Start owner session', in: 'owner_session', out: 'owner_session',
                  does: 'Sets an HttpOnly, SameSite=Strict cookie for 30 minutes.' },
                { id: 'private', kind: 'decision', name: 'Private HTTPS address?', test: 'the phone address is a private HTTPS origin',
                  branches: { private: 'server.api.owner.invite', otherwise: 'dash.notice (ui)' } },
                { id: 'download', kind: 'step', name: 'Download model', in: 'model_file', out: 'model_file',
                  does: 'Starts a model download from the library through the engine.', code: 'server/server/src/main/kotlin/com/venusta/server/InferenceAdmin.kt' },
                { id: 'invite', kind: 'step', name: 'Create invitation', in: 'invite_form', out: 'invite',
                  does: 'Creates a one-use code and a QR code with the phone address.', rules: ['1 to 168 hours', '1 to 20 uses'] }
              ] }
          ] },

        { id: 'db', kind: 'store', name: 'PostgreSQL', headline: 'PostgreSQL 17',
          keeps: ['user_account', 'session_tokens', 'invite', 'change_row'],
          does: 'Keeps accounts, sessions, invitations, records and the change log.',
          rules: ['No host port', 'Password authentication on the internal network'],
          code: 'server/server/src/main/resources/db/migration/001_initial_schema.sql' },

        { id: 'backup', kind: 'group', name: 'Backup service', does: 'Makes a verified encrypted backup every day.',
          code: 'server/infrastructure/backup/backup.sh',
          children: [
            { id: 'timer', kind: 'event', name: 'Backup time', trigger: 'The backup interval passes (24 hours by default)' },
            { id: 'dump', kind: 'step', name: 'Dump and encrypt', in: 'change_row', out: 'db_dump',
              does: 'Dumps the database and encrypts it with the backup passphrase.', rules: ['gpg AES256 with authenticated encryption'] },
            { id: 'verify', kind: 'decision', name: 'Backup readable?', test: 'the file decrypts and pg_restore can list it',
              branches: { readable: 'server.backup.publish', otherwise: 'server.backup.fail' } },
            { id: 'publish', kind: 'step', name: 'Publish', in: 'db_dump', out: 'server_backup',
              does: 'Publishes the backup with its checksum and deletes backups older than the retention.', rules: ['Kept 30 days by default'] },
            { id: 'fail', kind: 'step', name: 'Keep the last good one', in: 'db_dump', out: 'server_backup',
              does: 'Writes the error and keeps the previous backup. The container health check then fails.' }
          ] },
        { id: 'backups', kind: 'store', name: 'Backup folder', keeps: 'server_backup',
          does: 'Keeps encrypted backups outside the database volume, in server/data/backups.' },

        { id: 'ops', kind: 'group', name: 'Setup script', headline: 'venusta.py',
          does: 'The owner\'s commands: setup, status, dashboard, backups, restore drill and restore.',
          code: 'server/scripts/venusta.py',
          children: [
            { id: 'dashboard', kind: 'step', name: 'Open dashboard', in: 'none', out: 'owner_session',
              does: 'Asks the API for a one-use launch token with the admin key and opens the browser.' },
            { id: 'drill', kind: 'step', name: 'Restore drill', in: 'server_backup', out: 'none',
              does: 'Restores the latest backup into a throwaway database and counts the rows.', stops: 'It reports to the owner and deletes the throwaway database.' },
            { id: 'confirm', kind: 'decision', name: 'Owner typed RESTORE?', test: 'the owner typed RESTORE to replace the live database',
              branches: { typed: 'server.ops.restore', otherwise: 'server.ops.cancel' } },
            { id: 'cancel', kind: 'step', name: 'Cancel', in: 'none', out: 'none', does: 'Changes nothing and says so.' },
            { id: 'restore', kind: 'step', name: 'Restore live database', in: 'server_backup', out: 'none',
              does: 'Saves a safety backup, stops the API, replaces the database from the chosen backup, and starts the API.',
              failure: 'A failed restore leaves the safety backup; the owner restores from it the same way.' }
          ] },

        { id: 'inference', kind: 'group', name: 'Inference engine', headline: 'llama.cpp, NVIDIA GPU',
          does: 'Runs one server model at a time on the internal network.',
          code: 'server/docker-compose.yml',
          children: [
            { id: 'engine', kind: 'step', name: 'Generate', in: 'model_request', out: 'model_reply', does: 'Runs the model and streams tokens.' },
            { id: 'models', kind: 'store', name: 'Model files', keeps: 'model_file', does: 'Keeps downloaded model files in server/models.' }
          ] }
      ] }
  ],

  links: [
    'person -> app.main.save : taps (ui)',
    'person -> app.chat.ask : types or sends a photo (ui)',
    // Saving an entry
    { from: 'app.main.save', to: 'phone.ledger.write.validate', label: 'entry_form', contract: { mode: 'in-app call', timeout: 'none', retry: 'none; the user saves again' } },
    'phone.ledger.write.post -> phone.ledger.write.balanced : transaction',
    'phone.ledger.write.diff -> phone.ledger.write.totals : record_change',
    'phone.ledger.write.totals -> phone.ledger.write.queue : record_change',
    'phone.ledger.write.totals -> phone.ledger.write.save : record_change',
    'phone.ledger.write.totals -> phone.ledger.read.balances : period_total',
    'phone.ledger.read.balances -> phone.ledger.read.convert : balance',
    'phone.ledger.read.balances -> phone.ledger.read.check : balance',
    'phone.db -> phone.ledger.read.balances : period_total (store)',
    'phone.db -> phone.ledger.read.convert : exchange_rate (store)',
    'phone.db -> phone.ledger.read.statement : period_total (store)',
    'phone.db -> phone.ledger.write.locked : month_lock (store)',
    'phone.ledger.read.statement -> app.main.home : statement (ui)',
    'phone.ledger.read.check -> app.main.home : check_result (ui)',
    'phone.ledger.lock -> phone.db : month_lock (store)',
    'phone.ledger.migrate.start -> phone.ledger.migrate.convert : convert the old block (control)',
    'phone.db -> phone.ledger.migrate.convert : ledger_state (store)',
    'phone.ledger.migrate.convert -> phone.ledger.migrate.match : transaction',
    'phone.ledger.migrate.retire -> phone.db : transaction (store)',
    { from: 'app.main.check', to: 'phone.ledger.read.check', label: 'balance_check', contract: { mode: 'in-app call', timeout: 'none', retry: 'none; the user enters it again' } },
    { from: 'app.main.month', to: 'phone.ledger.read.statement', label: 'month and account', contract: { mode: 'in-app call', timeout: 'none', retry: 'none; the user opens it again' } },
    { from: 'app.main.lock', to: 'phone.ledger.lock', label: 'month_lock', contract: { mode: 'in-app call', timeout: 'none', retry: 'none; the user taps again' } },
    'phone.ledger.write.queue -> phone.ledger.write.save : sync_change',
    'phone.ledger.write.save -> phone.db : ledger_state (store)',
    'phone.ledger.read.convert -> app.main.home : summary (ui)',
    'phone.ledger.write.queue -> phone.sync.up.tick : start a sync (control, async)',
    'phone.ledger.remind.due -> phone.ledger.remind.find : check due payments (control)',
    'phone.db -> phone.ledger.remind.find : ledger_state (store)',
    'phone.ledger.remind.find -> app.main.notification : reminder (ui)',

    // Sync up and down
    'phone.sync.up.tick -> phone.sync.up.lock : start a sync (control)',
    'phone.db -> phone.sync.up.batch : sync_change (store)',
    { from: 'phone.sync.up.batch', to: 'server.edge.tls', label: 'push_request', contract: { mode: 'HTTPS POST /v1/sync/push with a bearer token', timeout: 'connect 8 s, read 15 s', retry: 'background work retries; a 401 renews the token once' } },
    'server.edge.tls -> server.edge.proxy : request',
    'server.edge.proxy -> server.api.sync.receive : push_request',
    'server.api.sync.receive -> server.api.sync.scope : sync_change',
    'server.api.sync.write -> server.db : change_row (store)',
    'server.api.sync.write -> server.api.sync.outcome : change_row',
    { from: 'server.api.sync.commit', to: 'phone.sync.up.resolve', label: 'push_result', kind: 'result', contract: { mode: 'HTTPS response, JSON', timeout: 'read 15 s', retry: 'a lost response is safe: the resend answers DUPLICATE' } },
    { from: 'server.api.sync.rollback', to: 'phone.sync.up.resolve', label: 'refused batch', kind: 'error', contract: { mode: 'HTTPS response, JSON', timeout: 'read 15 s', retry: 'rolled-back changes are sent again' } },
    'phone.sync.up.rebase -> phone.sync.up.batch : sync_change',
    'phone.sync.up.hold -> phone.db : held_change (store)',
    'phone.sync.up.hold -> app.settings.status : held_change (ui)',
    'phone.sync.up.hold -> phone.sync.down.pull : pull after holding (control)',
    { from: 'phone.sync.down.pull', to: 'server.edge.tls', label: 'pull_request', contract: { mode: 'HTTPS GET /v1/sync/pull with a bearer token', timeout: 'connect 8 s, read 15 s', retry: 'the next sync time' } },
    'server.edge.proxy -> server.api.sync.read : pull_request',
    'server.db -> server.api.sync.read : change_row (store)',
    { from: 'server.api.sync.read', to: 'phone.sync.down.merge', label: 'change_page', kind: 'result', contract: { mode: 'HTTPS response, JSON pages', timeout: 'read 15 s', retry: 'the cursor only moves after a page is saved' } },
    'phone.sync.down.apply -> phone.ledger.write.diff : ledger_state',

    // Assistant turn
    { from: 'app.chat.ask', to: 'phone.assistant.turn.context', label: 'chat_turn', contract: { mode: 'in-app call', timeout: 'none', retry: 'none; the user asks again' } },
    'phone.assistant.turn.context -> phone.assistant.turn.route : model_request',
    { from: 'phone.assistant.turn.local', to: 'nimbus', label: 'model_request', contract: { mode: 'Binder service, signature permission', timeout: 'Nimbus AI session limits', retry: 'none; the user sees that Nimbus AI is not ready' } },
    { from: 'nimbus', to: 'phone.assistant.turn.check', label: 'model_reply', kind: 'result', contract: { mode: 'Binder stream events', timeout: 'Nimbus AI session limits', retry: 'none' } },
    { from: 'phone.assistant.turn.remote', to: 'server.edge.tls', label: 'model_request', contract: { mode: 'HTTPS POST /v1/responses, streamed', timeout: 'connect 3 s, read 180 s', retry: 'none; the user asks again' } },
    'server.edge.proxy -> server.api.ai.ready : model_request',
    { from: 'server.api.ai.relay', to: 'server.inference.engine', label: 'model_request', contract: { mode: 'HTTP on the internal network', timeout: '2 min without tokens ends the stream', retry: 'none' } },
    'server.inference.models -> server.inference.engine : model_file (store)',
    { from: 'server.inference.engine', to: 'server.api.ai.stream', label: 'model_reply', kind: 'result', contract: { mode: 'HTTP stream', timeout: '2 min without tokens', retry: 'none' } },
    { from: 'server.api.ai.stream', to: 'phone.assistant.turn.check', label: 'model_reply', kind: 'result', contract: { mode: 'HTTPS stream', timeout: 'read 180 s', retry: 'none' } },
    { from: 'server.api.ai.unavailable', to: 'phone.assistant.turn.answer', label: 'api_error', kind: 'error', contract: { mode: 'HTTPS 503 JSON', timeout: 'read 180 s', retry: 'none; the user tries again or switches to On device' } },
    'phone.assistant.turn.answer -> phone.db : chat_message (store)',
    'phone.assistant.turn.answer -> app.chat.messages : chat_message (ui)',
    'phone.db -> phone.assistant.tools.read : ledger_state (store)',
    'phone.assistant.tools.read -> phone.assistant.turn.context : tool_result (result)',
    'phone.assistant.tools.setting -> phone.db : undo_record (store)',
    'phone.assistant.tools.setting -> phone.assistant.turn.context : setting changed (result)',
    'phone.assistant.tools.card -> phone.db : change_card (store)',
    'phone.assistant.tools.card -> app.chat.card : change_card (ui)',

    // Invoice photo
    { from: 'app.chat.ask', to: 'phone.invoice.ocr', label: 'invoice photo', contract: { mode: 'in-app call', timeout: 'none', retry: 'none' } },
    'phone.invoice.ocr -> phone.invoice.agree : invoice_text',

    // Confirm and Undo
    { from: 'app.chat.confirm', to: 'phone.assistant.confirm.still_valid', label: 'change_card', contract: { mode: 'in-app call', timeout: 'none', retry: 'none' } },
    'phone.assistant.confirm.keep -> phone.db : undo_record (store)',
    'phone.assistant.confirm.keep -> phone.ledger.write.post : change_card',
    'phone.ledger.read.convert -> app.chat.messages : what changed (ui)',
    { from: 'app.chat.undo', to: 'phone.assistant.confirm.unchanged', label: 'undo_record', contract: { mode: 'in-app call', timeout: 'none', retry: 'none' } },
    'phone.assistant.confirm.restore -> phone.ledger.write.post : entry_form',

    // Account
    { from: 'app.settings.sign_in', to: 'phone.account.send', label: 'credentials', contract: { mode: 'in-app call', timeout: 'none', retry: 'none' } },
    { from: 'app.settings.register', to: 'phone.account.send', label: 'invite and credentials', contract: { mode: 'in-app call', timeout: 'none', retry: 'none' } },
    { from: 'phone.account.send', to: 'server.edge.tls', label: 'credentials', contract: { mode: 'HTTPS POST /v1/auth/login or /v1/auth/register', timeout: 'connect 8 s, read 15 s', retry: 'none; the user tries again' } },
    'server.edge.proxy -> server.api.auth.limit : credentials',
    'server.api.auth.create -> server.db : user_account (store)',
    'server.api.auth.create -> server.api.auth.issue : user_account',
    'server.api.auth.issue -> server.db : session_tokens (store)',
    { from: 'server.api.auth.issue', to: 'phone.account.save', label: 'session_tokens', kind: 'result', contract: { mode: 'HTTPS response, JSON', timeout: 'read 15 s', retry: 'none' } },
    { from: 'server.api.auth.refuse', to: 'phone.account.error', label: 'api_error', kind: 'error', contract: { mode: 'HTTPS 401 or 429 JSON', timeout: 'read 15 s', retry: 'none; the user waits or checks the password' } },
    'phone.account.error -> app.main.notice : api_error (ui)',
    'phone.account.save -> phone.account.session : session_tokens (store)',
    'phone.account.save -> phone.sync.up.tick : download every record (control)',

    // Phone backups
    { from: 'app.settings.save_backup', to: 'phone.backup.encrypt', label: 'backup password', contract: { mode: 'in-app call', timeout: 'none', retry: 'none' } },
    'phone.db -> phone.backup.encrypt : ledger_state (store)',
    { from: 'phone.backup.encrypt', to: 'files', label: 'backup_file', contract: { mode: 'Android document picker or share sheet', timeout: 'none', retry: 'a cancelled save keeps the backup ready' } },
    { from: 'app.settings.restore', to: 'phone.backup.decrypt', label: 'backup password', contract: { mode: 'in-app call', timeout: 'none', retry: 'none' } },
    { from: 'files', to: 'phone.backup.decrypt', label: 'backup_file', contract: { mode: 'Android document picker', timeout: 'none', retry: 'none' } },
    'phone.backup.decrypt -> phone.backup.password : ledger_state',

    // Server backups and restore
    'server.backup.timer -> server.backup.dump : make a backup (control)',
    'server.db -> server.backup.dump : change_row (store)',
    'server.backup.dump -> server.backup.verify : db_dump',
    'server.backup.publish -> server.backups : server_backup (store)',
    'server.backup.fail -> server.backups : last error (store)',
    { from: 'owner', to: 'server.ops.drill', label: 'restore-drill', contract: { mode: 'command line', timeout: 'none', retry: 'none' } },
    'server.backups -> server.ops.drill : server_backup (store)',
    { from: 'server.ops.drill', to: 'owner', label: 'row counts', kind: 'result', contract: { mode: 'command line output', timeout: 'none', retry: 'none' } },
    { from: 'owner', to: 'server.ops.confirm', label: 'restore --from', contract: { mode: 'command line', timeout: 'none', retry: 'none' } },
    'server.backups -> server.ops.restore : server_backup (store)',
    'server.ops.restore -> server.backups : safety backup (store)',
    'server.ops.restore -> server.db : restored database (store)',
    { from: 'server.ops.cancel', to: 'owner', label: 'nothing changed', kind: 'result', contract: { mode: 'command line output', timeout: 'none', retry: 'none' } },

    // Owner dashboard
    { from: 'owner', to: 'server.ops.dashboard', label: 'dashboard', contract: { mode: 'command line', timeout: 'none', retry: 'none' } },
    { from: 'server.ops.dashboard', to: 'server.api.owner.launch', label: 'launch token', contract: { mode: 'HTTP on 127.0.0.1 with X-Admin-Key, then a browser redirect', timeout: 'token lives 60 s', retry: 'run the command again' } },
    'server.api.owner.session -> dash.page : owner_session (ui)',
    { from: 'dash.create_invite', to: 'server.api.owner.private', label: 'invite_form', contract: { mode: 'HTTPS POST with the owner cookie', timeout: 'browser default', retry: 'none; the owner clicks again' } },
    'server.api.owner.invite -> server.db : invite (store)',
    'server.api.owner.invite -> dash.qr : invite (ui)',
    { from: 'dash.get_model', to: 'server.api.owner.download', label: 'model name', contract: { mode: 'HTTPS POST with the owner cookie', timeout: 'browser default', retry: 'the owner starts it again' } },
    { from: 'server.api.owner.download', to: 'hosts', label: 'model_file', contract: { mode: 'HTTPS download through the engine', timeout: 'none; progress shows in the dashboard', retry: 'the owner starts it again' } },
    { from: 'hosts', to: 'server.inference.models', label: 'model_file', kind: 'result', contract: { mode: 'HTTPS download', timeout: 'none', retry: 'none' } },
    { from: 'app.settings.join', to: 'phone.account.join', label: 'invite', contract: { mode: 'in-app call', timeout: 'none', retry: 'none' } },
    { from: 'phone.account.join', to: 'server.edge.tls', label: 'group code', contract: { mode: 'HTTPS POST /v1/group-invites/accept', timeout: 'connect 8 s, read 15 s', retry: 'none; the user tries again' } },
    'server.edge.proxy -> server.api.groups.accept : invite',
    'server.api.groups.add -> server.db : membership (store)',
    { from: 'server.api.groups.add', to: 'phone.sync.up.tick', label: 'joined: sync now', kind: 'result', contract: { mode: 'HTTPS response, JSON', timeout: 'read 15 s', retry: 'none' } },
    { from: 'server.api.groups.refuse', to: 'phone.account.error', label: 'api_error', kind: 'error', contract: { mode: 'HTTPS 4xx JSON', timeout: 'read 15 s', retry: 'none' } }
  ],

  journeys: [
    { id: 'save_entry', name: 'The user saves an entry', type: 'user', critical: true, requirements: ['US-001', 'US-002', 'NFR-001'], paths: [
      'app.main.save -> phone.ledger.write.validate -> phone.ledger.write.post -> phone.ledger.write.balanced -> phone.ledger.write.locked -> phone.ledger.write.diff -> phone.ledger.write.totals -> phone.ledger.write.queue -> phone.ledger.write.save -> phone.db',
      'phone.ledger.write.totals -> phone.ledger.read.balances -> phone.ledger.read.convert -> app.main.home',
      'phone.db -> phone.ledger.read.balances',
      'phone.db -> phone.ledger.read.convert',
      'phone.ledger.write.balanced -> app.main.notice',
      'phone.ledger.write.locked -> app.main.notice',
      'phone.ledger.write.queue -> phone.sync.up.tick',
      'phone.ledger.write.validate -> app.main.notice'
    ], notes: { 'phone.ledger.write.save': 'The entry is safe on the phone before any network is used.', 'phone.ledger.write.totals': 'An edit to an entry from years ago changes one record and at most four monthly totals.' } },

    { id: 'person_uses', name: 'The phone user starts work', type: 'user', requirements: ['US-001', 'US-010'], paths: [
      'person -> app.main.save',
      'person -> app.chat.ask'
    ] },

    { id: 'person_uses', name: 'The phone user starts work', type: 'user', requirements: ['US-001', 'US-010'], paths: [
      'person -> app.main.save',
      'person -> app.chat.ask'
    ] },

    { id: 'reminder', name: 'A payment falls due', type: 'timer', requirements: ['US-005'], paths: [
      'phone.ledger.remind.due -> phone.ledger.remind.find -> app.main.notification',
      'phone.db -> phone.ledger.remind.find'
    ] },

    { id: 'sync_accepted', name: 'Changes go up and come down', type: 'timer', critical: true, requirements: ['US-015', 'NFR-005'], paths: [
      'phone.sync.up.tick -> phone.sync.up.lock -> phone.sync.up.batch -> server.edge.tls -> server.edge.proxy -> server.api.sync.receive -> server.api.sync.scope -> server.api.sync.version -> server.api.sync.write -> server.api.sync.outcome -> server.api.sync.commit -> phone.sync.up.resolve -> phone.sync.down.pull -> server.edge.tls -> server.edge.proxy -> server.api.sync.read -> phone.sync.down.merge -> phone.sync.down.apply -> phone.ledger.write.diff -> phone.ledger.write.totals -> phone.ledger.write.save -> phone.db',
      'phone.db -> phone.sync.up.batch',
      'server.api.sync.write -> server.db',
      'server.db -> server.api.sync.read'
    ], notes: { 'phone.sync.down.merge': 'A record still queued on this phone keeps the local copy until it is pushed.' } },

    { id: 'sync_conflict', name: 'Another phone changed the record first', type: 'timer', critical: true, requirements: ['US-015'], paths: [
      'phone.sync.up.tick -> phone.sync.up.lock -> phone.sync.up.batch -> server.edge.tls -> server.edge.proxy -> server.api.sync.receive -> server.api.sync.scope -> server.api.sync.version -> server.api.sync.outcome -> server.api.sync.rollback -> phone.sync.up.resolve -> phone.sync.up.rebase -> phone.sync.up.batch'
    ], notes: { 'phone.sync.up.rebase': 'Last writer wins: the change is set on the newer version and sent again.' } },

    { id: 'sync_refused', name: 'The server refuses a change', type: 'timer', critical: true, requirements: ['US-015', 'US-008'], paths: [
      'phone.sync.up.tick -> phone.sync.up.lock -> phone.sync.up.batch -> server.edge.tls -> server.edge.proxy -> server.api.sync.receive -> server.api.sync.scope -> server.api.sync.outcome -> server.api.sync.rollback -> phone.sync.up.resolve -> phone.sync.up.hold -> phone.db',
      'phone.sync.up.hold -> app.settings.status',
      'phone.sync.up.hold -> phone.sync.down.pull -> server.edge.tls'
    ], notes: { 'server.api.sync.scope': 'For example, the user left the group.' } },

    { id: 'sync_busy', name: 'A sync is already running', type: 'timer', requirements: ['US-015'], paths: [
      'phone.sync.up.tick -> phone.sync.up.lock -> app.settings.status'
    ] },

    { id: 'pull_keeps_local', name: 'A pulled change meets a queued local change', type: 'timer', critical: true, requirements: ['US-015', 'NFR-001'], paths: [
      'phone.sync.down.pull -> server.edge.tls -> server.edge.proxy -> server.api.sync.read -> phone.sync.down.merge -> phone.ledger.write.save -> phone.db',
      'phone.sync.down.merge -> phone.sync.down.apply -> phone.ledger.write.diff -> phone.ledger.write.totals -> phone.ledger.write.save'
    ] },

    { id: 'ask_on_device', name: 'The user asks a question, answered on the phone', type: 'user', critical: true, requirements: ['US-010', 'NFR-008'], paths: [
      'app.chat.ask -> phone.assistant.turn.context -> phone.assistant.turn.route -> phone.assistant.turn.local -> nimbus -> phone.assistant.turn.check -> phone.assistant.tools.kind -> phone.assistant.tools.read -> phone.assistant.turn.context',
      'phone.db -> phone.assistant.tools.read',
      'phone.assistant.turn.check -> phone.assistant.turn.answer -> app.chat.messages',
      'phone.assistant.turn.answer -> phone.db',
      'phone.assistant.turn.check -> phone.assistant.turn.context'
    ], notes: { 'phone.assistant.tools.read': 'The app calculates the facts; the model only words the answer.', 'phone.assistant.turn.check': 'A wrong tool call goes back to the model with the exact mistake.' } },

    { id: 'ask_server', name: 'The user asks a question, answered by the server AI', type: 'user', requirements: ['US-019'], paths: [
      'app.chat.ask -> phone.assistant.turn.context -> phone.assistant.turn.route -> phone.assistant.turn.remote -> server.edge.tls -> server.edge.proxy -> server.api.ai.ready -> server.api.ai.relay -> server.inference.engine -> server.api.ai.stream -> phone.assistant.turn.check -> phone.assistant.turn.answer -> app.chat.messages',
      'server.inference.models -> server.inference.engine',
      'server.api.ai.ready -> server.api.ai.unavailable -> phone.assistant.turn.answer'
    ] },

    { id: 'assistant_prepares_change', name: 'The assistant prepares a change card', type: 'user', critical: true, requirements: ['US-011'], paths: [
      'app.chat.ask -> phone.assistant.turn.context -> phone.assistant.turn.route -> phone.assistant.turn.local -> nimbus -> phone.assistant.turn.check -> phone.assistant.tools.kind -> phone.assistant.tools.card -> app.chat.card',
      'phone.assistant.tools.card -> phone.db'
    ], notes: { 'phone.assistant.tools.card': 'Nothing changes until the user taps the card.' } },

    { id: 'assistant_setting', name: 'The assistant changes a setting', type: 'user', critical: true, requirements: ['US-011'], paths: [
      'app.chat.ask -> phone.assistant.turn.context -> phone.assistant.turn.route -> phone.assistant.turn.local -> nimbus -> phone.assistant.turn.check -> phone.assistant.tools.kind -> phone.assistant.tools.allowed -> phone.assistant.tools.setting -> phone.assistant.turn.context -> phone.assistant.turn.route',
      'phone.assistant.turn.check -> phone.assistant.turn.answer -> app.chat.messages',
      'phone.assistant.tools.setting -> phone.db',
      'phone.assistant.tools.allowed -> phone.assistant.turn.context'
    ], notes: { 'phone.assistant.tools.allowed': 'Security settings are refused, and the model tells the user where to change them.' } },

    { id: 'confirm_change', name: 'The user confirms a change card', type: 'user', critical: true, requirements: ['US-011', 'NFR-001'], paths: [
      'app.chat.confirm -> phone.assistant.confirm.still_valid -> phone.assistant.confirm.keep -> phone.ledger.write.post -> phone.ledger.write.balanced -> phone.ledger.write.locked -> phone.ledger.write.diff -> phone.ledger.write.totals -> phone.ledger.write.queue -> phone.ledger.write.save -> phone.db',
      'phone.assistant.confirm.keep -> phone.db',
      'phone.ledger.write.totals -> phone.ledger.read.balances -> phone.ledger.read.convert -> app.chat.messages',
      'phone.assistant.confirm.still_valid -> app.main.notice'
    ] },

    { id: 'undo_change', name: 'The user taps Undo', type: 'user', critical: true, requirements: ['US-011'], paths: [
      'app.chat.undo -> phone.assistant.confirm.unchanged -> phone.assistant.confirm.restore -> phone.ledger.write.post -> phone.ledger.write.balanced -> phone.ledger.write.locked -> phone.ledger.write.diff -> phone.ledger.write.totals -> phone.ledger.write.queue -> phone.ledger.write.save -> phone.db',
      'phone.assistant.confirm.unchanged -> app.main.notice'
    ], notes: { 'phone.assistant.confirm.unchanged': 'Undo never overwrites a change made after the assistant change.' } },

    { id: 'scan_invoice', name: 'The user sends an invoice photo', type: 'user', requirements: ['US-009'], paths: [
      'app.chat.ask -> phone.invoice.ocr -> phone.invoice.agree -> phone.assistant.tools.card -> app.chat.card',
      'phone.invoice.agree -> app.chat.card'
    ], notes: { 'phone.invoice.agree': 'When totals disagree, the card opens the full review instead of one-tap Save.' } },

    { id: 'sign_in', name: 'The user signs in', type: 'user', critical: true, requirements: ['US-014', 'NFR-002'], paths: [
      'app.settings.sign_in -> phone.account.send -> server.edge.tls -> server.edge.proxy -> server.api.auth.limit -> server.api.auth.verify -> server.api.auth.issue -> phone.account.save -> phone.account.session',
      'server.api.auth.issue -> server.db',
      'phone.account.save -> phone.sync.up.tick -> phone.sync.up.lock -> phone.sync.up.batch -> server.edge.tls',
      'server.api.auth.limit -> server.api.auth.refuse -> phone.account.error -> app.main.notice',
      'server.api.auth.verify -> server.api.auth.refuse'
    ], notes: { 'phone.account.save': 'Signing in replaces this phone\'s ledger with the account\'s records.' } },

    { id: 'register', name: 'A new user joins with an invitation', type: 'user', critical: true, requirements: ['US-014'], paths: [
      'app.settings.register -> phone.account.send -> server.edge.tls -> server.edge.proxy -> server.api.auth.limit -> server.api.auth.invite -> server.api.auth.create -> server.api.auth.issue -> phone.account.save -> phone.account.session',
      'server.api.auth.create -> server.db',
      'server.api.auth.invite -> server.api.auth.refuse -> phone.account.error -> app.main.notice'
    ] },

    { id: 'backup_phone', name: 'The user saves an encrypted backup', type: 'user', critical: true, requirements: ['US-012', 'NFR-004'], paths: [
      'app.settings.save_backup -> phone.backup.encrypt -> files',
      'phone.db -> phone.backup.encrypt'
    ] },

    { id: 'restore_phone', name: 'The user restores a backup', type: 'user', critical: true, requirements: ['US-012'], paths: [
      'app.settings.restore -> phone.backup.decrypt -> phone.backup.password -> phone.ledger.write.diff -> phone.ledger.write.totals -> phone.ledger.write.save -> phone.db',
      'files -> phone.backup.decrypt',
      'phone.backup.password -> app.main.notice'
    ] },

    { id: 'backup_server', name: 'The daily server backup runs', type: 'timer', critical: true, requirements: ['US-017', 'NFR-004'], paths: [
      'server.backup.timer -> server.backup.dump -> server.backup.verify -> server.backup.publish -> server.backups',
      'server.db -> server.backup.dump',
      'server.backup.verify -> server.backup.fail -> server.backups'
    ] },

    { id: 'restore_drill', name: 'The owner runs a restore drill', type: 'user', requirements: ['US-017'], paths: [
      'owner -> server.ops.drill -> owner',
      'server.backups -> server.ops.drill'
    ] },

    { id: 'restore_server', name: 'The owner restores the live database', type: 'user', critical: true, requirements: ['US-018'], paths: [
      'owner -> server.ops.confirm -> server.ops.restore -> server.db',
      'server.backups -> server.ops.restore',
      'server.ops.restore -> server.backups',
      'server.ops.confirm -> server.ops.cancel -> owner'
    ], notes: { 'server.ops.restore': 'A safety backup of the live database is saved first.' } },

    { id: 'owner_opens_dashboard', name: 'The owner opens the dashboard', type: 'user', requirements: ['US-016'], paths: [
      'owner -> server.ops.dashboard -> server.api.owner.launch -> server.api.owner.session -> dash.page',
      'server.api.owner.launch -> dash.notice',
    ] },

    { id: 'owner_creates_invite', name: 'The owner creates an invitation', type: 'user', requirements: ['US-016', 'US-014'], paths: [
      'dash.create_invite -> server.api.owner.private -> server.api.owner.invite -> dash.qr',
      'server.api.owner.invite -> server.db',
      'server.api.owner.private -> dash.notice'
    ] },

    { id: 'owner_downloads_model', name: 'The owner downloads a server model', type: 'user', requirements: ['US-019'], paths: [
      'dash.get_model -> server.api.owner.download -> hosts -> server.inference.models'
    ] },

    { id: 'join_group', name: 'A user joins a group with a code', type: 'user', critical: true, requirements: ['US-008'], paths: [
      'app.settings.join -> phone.account.join -> server.edge.tls -> server.edge.proxy -> server.api.groups.accept -> server.api.groups.add -> phone.sync.up.tick -> phone.sync.up.lock -> phone.sync.up.batch -> server.edge.tls',
      'server.api.groups.add -> server.db',
      'server.api.groups.accept -> server.api.groups.refuse -> phone.account.error -> app.main.notice'
    ], notes: { 'server.api.groups.add': 'Joining one group never shares another group.' } },
    { id: 'balance_check', name: 'The user checks an account against a statement', type: 'user', paths: [
      'app.main.check -> phone.ledger.read.check -> app.main.home',
      'phone.db -> phone.ledger.read.balances -> phone.ledger.read.check'
    ] },
    { id: 'monthly_statement', name: 'The user opens a monthly statement', type: 'user', paths: [
      'app.main.month -> phone.ledger.read.statement -> app.main.home',
      'phone.db -> phone.ledger.read.statement'
    ] },
    { id: 'lock_month', name: 'The user locks a checked month', type: 'user', paths: [
      'app.main.lock -> phone.ledger.lock -> phone.db',
      'phone.db -> phone.ledger.write.locked -> app.main.notice'
    ] },
    { id: 'migrate_ledger', name: 'The first start converts the old ledger', type: 'signal', critical: true, requirements: ['NFR-001'], paths: [
      'phone.ledger.migrate.start -> phone.ledger.migrate.convert -> phone.ledger.migrate.match -> phone.ledger.migrate.retire -> phone.db',
      'phone.db -> phone.ledger.migrate.convert',
      'phone.ledger.migrate.match -> phone.ledger.migrate.keep'
    ], notes: { 'phone.ledger.migrate.match': 'The old block is removed only when every balance matches.' } }
  ]
};
