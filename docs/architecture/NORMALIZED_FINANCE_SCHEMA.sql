-- Nimbus Finance canonical normalized storage contract v1
-- SQLite/Room-compatible reference DDL. PostgreSQL uses equivalent native
-- UUID, DATE, TIMESTAMPTZ, JSONB and CHECK types while preserving these names,
-- keys and invariants.

PRAGMA foreign_keys = ON;

CREATE TABLE currency_units (
    code TEXT NOT NULL PRIMARY KEY CHECK(length(code) = 3 AND code = upper(code)),
    minor_unit_digits INTEGER NOT NULL CHECK(minor_unit_digits BETWEEN 0 AND 9)
);

CREATE TABLE ledger_books (
    id TEXT NOT NULL PRIMARY KEY,
    book_type TEXT NOT NULL CHECK(book_type IN ('PERSONAL','GROUP','BUSINESS')),
    owner_scope_type TEXT NOT NULL CHECK(owner_scope_type IN ('PERSONAL','GROUP','BUSINESS')),
    owner_scope_id TEXT NOT NULL,
    name TEXT NOT NULL CHECK(length(name) BETWEEN 1 AND 120),
    base_currency_code TEXT NOT NULL REFERENCES currency_units(code),
    active INTEGER NOT NULL DEFAULT 1 CHECK(active IN (0,1)),
    created_at_millis INTEGER NOT NULL,
    updated_at_millis INTEGER NOT NULL,
    deleted_at_millis INTEGER
);
CREATE INDEX idx_ledger_books_scope ON ledger_books(owner_scope_type, owner_scope_id, active);

CREATE TABLE ledger_accounts (
    id TEXT NOT NULL PRIMARY KEY,
    book_id TEXT NOT NULL REFERENCES ledger_books(id),
    code TEXT NOT NULL,
    name TEXT NOT NULL CHECK(length(name) BETWEEN 1 AND 120),
    account_class TEXT NOT NULL CHECK(account_class IN ('ASSET','LIABILITY','EQUITY','INCOME','EXPENSE')),
    subtype TEXT NOT NULL,
    currency_code TEXT NOT NULL REFERENCES currency_units(code),
    active INTEGER NOT NULL DEFAULT 1 CHECK(active IN (0,1)),
    archived_at_millis INTEGER,
    created_at_millis INTEGER NOT NULL,
    updated_at_millis INTEGER NOT NULL,
    UNIQUE(book_id, code)
);
CREATE INDEX idx_ledger_accounts_book_class ON ledger_accounts(book_id, account_class, active);

CREATE TABLE categories (
    id TEXT NOT NULL PRIMARY KEY,
    book_id TEXT NOT NULL REFERENCES ledger_books(id),
    ledger_account_id TEXT NOT NULL UNIQUE REFERENCES ledger_accounts(id),
    kind TEXT NOT NULL CHECK(kind IN ('INCOME','EXPENSE')),
    name TEXT NOT NULL CHECK(length(name) BETWEEN 1 AND 80),
    semantic_key TEXT,
    active INTEGER NOT NULL DEFAULT 1 CHECK(active IN (0,1)),
    created_at_millis INTEGER NOT NULL,
    updated_at_millis INTEGER NOT NULL,
    deleted_at_millis INTEGER
);
CREATE UNIQUE INDEX idx_categories_active_name ON categories(book_id, kind, name) WHERE deleted_at_millis IS NULL;
CREATE INDEX idx_categories_semantic ON categories(book_id, semantic_key);

CREATE TABLE financial_accounts (
    id TEXT NOT NULL PRIMARY KEY,
    book_id TEXT NOT NULL REFERENCES ledger_books(id),
    ledger_account_id TEXT NOT NULL UNIQUE REFERENCES ledger_accounts(id),
    name TEXT NOT NULL CHECK(length(name) BETWEEN 1 AND 120),
    account_type TEXT NOT NULL,
    nature TEXT NOT NULL CHECK(nature IN ('ASSET','LIABILITY')),
    liquidity TEXT NOT NULL CHECK(liquidity IN ('LIQUID','NON_LIQUID')),
    currency_code TEXT NOT NULL REFERENCES currency_units(code),
    opened_epoch_day INTEGER NOT NULL,
    active INTEGER NOT NULL DEFAULT 1 CHECK(active IN (0,1)),
    archived_at_millis INTEGER,
    created_at_millis INTEGER NOT NULL,
    updated_at_millis INTEGER NOT NULL,
    deleted_at_millis INTEGER
);
CREATE INDEX idx_financial_accounts_book ON financial_accounts(book_id, active, nature, liquidity);
CREATE INDEX idx_financial_accounts_type ON financial_accounts(book_id, account_type, active);

CREATE TABLE counterparties (
    id TEXT NOT NULL PRIMARY KEY,
    scope_type TEXT NOT NULL CHECK(scope_type IN ('PERSONAL','GROUP','BUSINESS')),
    scope_id TEXT NOT NULL,
    counterparty_type TEXT NOT NULL,
    display_name TEXT NOT NULL CHECK(length(display_name) BETWEEN 1 AND 160),
    normalized_search_name TEXT NOT NULL CHECK(length(normalized_search_name) BETWEEN 1 AND 200),
    active INTEGER NOT NULL DEFAULT 1 CHECK(active IN (0,1)),
    created_at_millis INTEGER NOT NULL,
    updated_at_millis INTEGER NOT NULL,
    deleted_at_millis INTEGER
);
CREATE INDEX idx_counterparties_search ON counterparties(scope_type, scope_id, normalized_search_name, active);

CREATE TABLE journal_entries (
    id TEXT NOT NULL PRIMARY KEY,
    book_id TEXT NOT NULL REFERENCES ledger_books(id),
    business_epoch_day INTEGER NOT NULL,
    minute_of_day INTEGER CHECK(minute_of_day IS NULL OR minute_of_day BETWEEN 0 AND 1439),
    recorded_at_millis INTEGER NOT NULL,
    zone_id TEXT NOT NULL CHECK(length(zone_id) BETWEEN 1 AND 80),
    description TEXT NOT NULL CHECK(length(description) BETWEEN 1 AND 240),
    source_type TEXT NOT NULL,
    source_id TEXT NOT NULL,
    status TEXT NOT NULL CHECK(status IN ('DRAFT','POSTED','REVERSED')),
    reverses_entry_id TEXT REFERENCES journal_entries(id),
    reversed_by_entry_id TEXT REFERENCES journal_entries(id),
    command_id TEXT,
    posted_at_millis INTEGER,
    version INTEGER NOT NULL DEFAULT 1 CHECK(version > 0),
    created_at_millis INTEGER NOT NULL,
    updated_at_millis INTEGER NOT NULL,
    UNIQUE(book_id, source_type, source_id, id)
);
CREATE UNIQUE INDEX idx_journal_entries_command ON journal_entries(command_id) WHERE command_id IS NOT NULL;
CREATE INDEX idx_journal_entries_book_date ON journal_entries(book_id, business_epoch_day, status);
CREATE INDEX idx_journal_entries_source ON journal_entries(source_type, source_id);

-- amount_minor is debit-positive and credit-negative. Posting services must
-- prove SUM(amount_minor)=0 independently for every entry/currency before POSTED.
CREATE TABLE journal_postings (
    id TEXT NOT NULL PRIMARY KEY,
    journal_entry_id TEXT NOT NULL REFERENCES journal_entries(id) ON DELETE RESTRICT,
    ledger_account_id TEXT NOT NULL REFERENCES ledger_accounts(id),
    amount_minor INTEGER NOT NULL CHECK(amount_minor <> 0),
    currency_code TEXT NOT NULL REFERENCES currency_units(code),
    category_id TEXT REFERENCES categories(id),
    counterparty_id TEXT REFERENCES counterparties(id),
    dimensions_json TEXT NOT NULL DEFAULT '{}',
    created_at_millis INTEGER NOT NULL
);
CREATE INDEX idx_journal_postings_entry ON journal_postings(journal_entry_id);
CREATE INDEX idx_journal_postings_account ON journal_postings(ledger_account_id, journal_entry_id);
CREATE INDEX idx_journal_postings_category ON journal_postings(category_id, journal_entry_id);

CREATE TABLE cross_book_links (
    id TEXT NOT NULL PRIMARY KEY,
    correlation_type TEXT NOT NULL,
    source_entity_id TEXT NOT NULL,
    from_journal_entry_id TEXT NOT NULL REFERENCES journal_entries(id),
    to_journal_entry_id TEXT NOT NULL REFERENCES journal_entries(id),
    created_at_millis INTEGER NOT NULL,
    CHECK(from_journal_entry_id <> to_journal_entry_id)
);
CREATE INDEX idx_cross_book_source ON cross_book_links(correlation_type, source_entity_id);

CREATE TABLE expense_sets (
    id TEXT NOT NULL PRIMARY KEY,
    book_id TEXT NOT NULL REFERENCES ledger_books(id),
    name TEXT NOT NULL CHECK(length(name) BETWEEN 1 AND 120),
    description TEXT NOT NULL DEFAULT '' CHECK(length(description) <= 1000),
    active INTEGER NOT NULL DEFAULT 1 CHECK(active IN (0,1)),
    created_at_millis INTEGER NOT NULL,
    updated_at_millis INTEGER NOT NULL,
    deleted_at_millis INTEGER
);

CREATE TABLE transactions (
    id TEXT NOT NULL PRIMARY KEY,
    book_id TEXT NOT NULL REFERENCES ledger_books(id),
    account_id TEXT NOT NULL REFERENCES financial_accounts(id),
    direction TEXT NOT NULL CHECK(direction IN ('INCOME','EXPENSE')),
    amount_minor INTEGER NOT NULL CHECK(amount_minor > 0),
    currency_code TEXT NOT NULL REFERENCES currency_units(code),
    business_epoch_day INTEGER NOT NULL,
    minute_of_day INTEGER CHECK(minute_of_day IS NULL OR minute_of_day BETWEEN 0 AND 1439),
    recorded_at_millis INTEGER NOT NULL,
    zone_id TEXT NOT NULL,
    category_id TEXT REFERENCES categories(id),
    counterparty_id TEXT REFERENCES counterparties(id),
    merchant TEXT NOT NULL DEFAULT '' CHECK(length(merchant) <= 160),
    payment_method TEXT NOT NULL DEFAULT '' CHECK(length(payment_method) <= 80),
    note TEXT NOT NULL DEFAULT '' CHECK(length(note) <= 2000),
    expense_set_id TEXT REFERENCES expense_sets(id),
    schedule_occurrence_id TEXT,
    journal_entry_id TEXT NOT NULL UNIQUE REFERENCES journal_entries(id),
    reversed_by_transaction_id TEXT REFERENCES transactions(id),
    created_at_millis INTEGER NOT NULL,
    updated_at_millis INTEGER NOT NULL,
    deleted_at_millis INTEGER
);
CREATE INDEX idx_transactions_book_date ON transactions(book_id, business_epoch_day, direction);
CREATE INDEX idx_transactions_account_date ON transactions(account_id, business_epoch_day);
CREATE INDEX idx_transactions_category_date ON transactions(category_id, business_epoch_day);
CREATE INDEX idx_transactions_counterparty_date ON transactions(counterparty_id, business_epoch_day);

CREATE TABLE transaction_allocations (
    id TEXT NOT NULL PRIMARY KEY,
    transaction_id TEXT NOT NULL REFERENCES transactions(id) ON DELETE CASCADE,
    position INTEGER NOT NULL CHECK(position >= 0),
    category_id TEXT NOT NULL REFERENCES categories(id),
    amount_minor INTEGER NOT NULL CHECK(amount_minor > 0),
    currency_code TEXT NOT NULL REFERENCES currency_units(code),
    description TEXT NOT NULL DEFAULT '' CHECK(length(description) <= 160),
    UNIQUE(transaction_id, position)
);
CREATE INDEX idx_transaction_allocations_category ON transaction_allocations(category_id, transaction_id);

CREATE TABLE transfers (
    id TEXT NOT NULL PRIMARY KEY,
    book_id TEXT NOT NULL REFERENCES ledger_books(id),
    from_account_id TEXT NOT NULL REFERENCES financial_accounts(id),
    to_account_id TEXT NOT NULL REFERENCES financial_accounts(id),
    amount_minor INTEGER NOT NULL CHECK(amount_minor > 0),
    currency_code TEXT NOT NULL REFERENCES currency_units(code),
    business_epoch_day INTEGER NOT NULL,
    minute_of_day INTEGER CHECK(minute_of_day IS NULL OR minute_of_day BETWEEN 0 AND 1439),
    recorded_at_millis INTEGER NOT NULL,
    zone_id TEXT NOT NULL,
    note TEXT NOT NULL DEFAULT '' CHECK(length(note) <= 2000),
    journal_entry_id TEXT NOT NULL UNIQUE REFERENCES journal_entries(id),
    created_at_millis INTEGER NOT NULL,
    updated_at_millis INTEGER NOT NULL,
    deleted_at_millis INTEGER,
    CHECK(from_account_id <> to_account_id)
);
CREATE INDEX idx_transfers_book_date ON transfers(book_id, business_epoch_day);

CREATE TABLE budgets (
    id TEXT NOT NULL PRIMARY KEY,
    book_id TEXT NOT NULL REFERENCES ledger_books(id),
    category_id TEXT NOT NULL REFERENCES categories(id),
    limit_minor INTEGER NOT NULL CHECK(limit_minor > 0),
    currency_code TEXT NOT NULL REFERENCES currency_units(code),
    cycle_type TEXT NOT NULL CHECK(cycle_type IN ('WEEKLY','MONTHLY','PERSONAL_CYCLE','YEARLY','CUSTOM')),
    active_from_epoch_day INTEGER NOT NULL,
    active_until_epoch_day INTEGER,
    active INTEGER NOT NULL DEFAULT 1 CHECK(active IN (0,1)),
    created_at_millis INTEGER NOT NULL,
    updated_at_millis INTEGER NOT NULL,
    deleted_at_millis INTEGER,
    CHECK(active_until_epoch_day IS NULL OR active_until_epoch_day >= active_from_epoch_day)
);
CREATE INDEX idx_budgets_book_category ON budgets(book_id, category_id, active);

CREATE TABLE loans (
    id TEXT NOT NULL PRIMARY KEY,
    book_id TEXT NOT NULL REFERENCES ledger_books(id),
    counterparty_id TEXT NOT NULL REFERENCES counterparties(id),
    direction TEXT NOT NULL CHECK(direction IN ('BORROWED','LENT')),
    purpose TEXT NOT NULL,
    principal_minor INTEGER NOT NULL CHECK(principal_minor > 0),
    currency_code TEXT NOT NULL REFERENCES currency_units(code),
    funding_account_id TEXT REFERENCES financial_accounts(id),
    start_epoch_day INTEGER NOT NULL,
    rate_mode TEXT NOT NULL CHECK(rate_mode IN ('FIXED','DERIVED','VARIABLE','INTEREST_FREE')),
    annual_rate_bps INTEGER NOT NULL CHECK(annual_rate_bps BETWEEN 0 AND 1000000),
    plan_type TEXT NOT NULL CHECK(plan_type IN ('ONE_TIME','FIXED_PAYMENT','EMI','CUSTOM')),
    term_months INTEGER CHECK(term_months IS NULL OR term_months > 0),
    regular_payment_minor INTEGER CHECK(regular_payment_minor IS NULL OR regular_payment_minor > 0),
    first_due_epoch_day INTEGER,
    reconciliation_balance_minor INTEGER,
    reconciliation_epoch_day INTEGER,
    status TEXT NOT NULL CHECK(status IN ('ACTIVE','SETTLED','DEFAULTED','CANCELLED')),
    origination_journal_entry_id TEXT REFERENCES journal_entries(id),
    created_at_millis INTEGER NOT NULL,
    updated_at_millis INTEGER NOT NULL,
    deleted_at_millis INTEGER,
    CHECK((reconciliation_balance_minor IS NULL) = (reconciliation_epoch_day IS NULL))
);
CREATE INDEX idx_loans_book_status ON loans(book_id, status, direction);
CREATE INDEX idx_loans_counterparty ON loans(counterparty_id, status);

CREATE TABLE loan_payments (
    id TEXT NOT NULL PRIMARY KEY,
    loan_id TEXT NOT NULL REFERENCES loans(id),
    account_id TEXT REFERENCES financial_accounts(id),
    total_minor INTEGER NOT NULL CHECK(total_minor > 0),
    principal_minor INTEGER NOT NULL CHECK(principal_minor >= 0),
    interest_minor INTEGER NOT NULL CHECK(interest_minor >= 0),
    currency_code TEXT NOT NULL REFERENCES currency_units(code),
    business_epoch_day INTEGER NOT NULL,
    minute_of_day INTEGER CHECK(minute_of_day IS NULL OR minute_of_day BETWEEN 0 AND 1439),
    recorded_at_millis INTEGER NOT NULL,
    zone_id TEXT NOT NULL,
    schedule_occurrence_id TEXT,
    affects_cash INTEGER NOT NULL CHECK(affects_cash IN (0,1)),
    journal_entry_id TEXT UNIQUE REFERENCES journal_entries(id),
    created_at_millis INTEGER NOT NULL,
    updated_at_millis INTEGER NOT NULL,
    deleted_at_millis INTEGER,
    CHECK(principal_minor + interest_minor = total_minor),
    CHECK(affects_cash = 0 OR (account_id IS NOT NULL AND journal_entry_id IS NOT NULL))
);
CREATE INDEX idx_loan_payments_loan_date ON loan_payments(loan_id, business_epoch_day);

CREATE TABLE payment_schedules (
    id TEXT NOT NULL PRIMARY KEY,
    book_id TEXT NOT NULL REFERENCES ledger_books(id),
    schedule_kind TEXT NOT NULL CHECK(schedule_kind IN ('SUBSCRIPTION','UTILITY_BILL','INSURANCE','RENT','MEMBERSHIP','LOAN_PAYMENT','TAX','INCOME','OTHER')),
    title TEXT NOT NULL CHECK(length(title) BETWEEN 1 AND 160),
    expected_amount_minor INTEGER NOT NULL CHECK(expected_amount_minor > 0),
    currency_code TEXT NOT NULL REFERENCES currency_units(code),
    default_account_id TEXT REFERENCES financial_accounts(id),
    default_category_id TEXT REFERENCES categories(id),
    counterparty_id TEXT REFERENCES counterparties(id),
    interval_count INTEGER NOT NULL CHECK(interval_count BETWEEN 1 AND 10000),
    interval_unit TEXT NOT NULL CHECK(interval_unit IN ('DAY','WEEK','MONTH','YEAR')),
    anchor_epoch_day INTEGER NOT NULL,
    end_epoch_day INTEGER,
    reminder_days_before INTEGER NOT NULL CHECK(reminder_days_before BETWEEN 0 AND 365),
    active INTEGER NOT NULL DEFAULT 1 CHECK(active IN (0,1)),
    created_at_millis INTEGER NOT NULL,
    updated_at_millis INTEGER NOT NULL,
    deleted_at_millis INTEGER,
    CHECK(end_epoch_day IS NULL OR end_epoch_day >= anchor_epoch_day)
);
CREATE INDEX idx_payment_schedules_book_kind ON payment_schedules(book_id, schedule_kind, active);

CREATE TABLE schedule_occurrences (
    id TEXT NOT NULL PRIMARY KEY,
    schedule_id TEXT NOT NULL REFERENCES payment_schedules(id),
    due_epoch_day INTEGER NOT NULL,
    expected_amount_minor INTEGER NOT NULL CHECK(expected_amount_minor > 0),
    currency_code TEXT NOT NULL REFERENCES currency_units(code),
    status TEXT NOT NULL CHECK(status IN ('DUE','PAID','SKIPPED','CANCELLED')),
    linked_transaction_id TEXT REFERENCES transactions(id),
    linked_loan_payment_id TEXT REFERENCES loan_payments(id),
    completed_at_millis INTEGER,
    created_at_millis INTEGER NOT NULL,
    updated_at_millis INTEGER NOT NULL,
    UNIQUE(schedule_id, due_epoch_day),
    CHECK(
        (status = 'PAID' AND completed_at_millis IS NOT NULL AND (linked_transaction_id IS NOT NULL OR linked_loan_payment_id IS NOT NULL))
        OR
        (status <> 'PAID' AND completed_at_millis IS NULL AND linked_transaction_id IS NULL AND linked_loan_payment_id IS NULL)
    )
);
CREATE INDEX idx_schedule_occurrences_due ON schedule_occurrences(status, due_epoch_day);

CREATE TABLE credit_card_profiles (
    account_id TEXT NOT NULL PRIMARY KEY REFERENCES financial_accounts(id),
    credit_limit_minor INTEGER CHECK(credit_limit_minor IS NULL OR credit_limit_minor > 0),
    currency_code TEXT REFERENCES currency_units(code),
    statement_day INTEGER CHECK(statement_day IS NULL OR statement_day BETWEEN 1 AND 31),
    payment_due_day INTEGER CHECK(payment_due_day IS NULL OR payment_due_day BETWEEN 1 AND 31),
    annual_rate_bps INTEGER CHECK(annual_rate_bps IS NULL OR annual_rate_bps BETWEEN 0 AND 1000000),
    minimum_payment_kind TEXT CHECK(minimum_payment_kind IS NULL OR minimum_payment_kind IN ('FIXED','PERCENTAGE','GREATER_OF_FIXED_OR_PERCENTAGE','FULL_BALANCE')),
    minimum_payment_fixed_minor INTEGER CHECK(minimum_payment_fixed_minor IS NULL OR minimum_payment_fixed_minor > 0),
    minimum_payment_bps INTEGER CHECK(minimum_payment_bps IS NULL OR minimum_payment_bps BETWEEN 0 AND 10000),
    grace_period_days INTEGER CHECK(grace_period_days IS NULL OR grace_period_days BETWEEN 0 AND 365),
    created_at_millis INTEGER NOT NULL,
    updated_at_millis INTEGER NOT NULL
);

CREATE TABLE investments (
    id TEXT NOT NULL PRIMARY KEY,
    personal_book_id TEXT NOT NULL REFERENCES ledger_books(id),
    business_book_id TEXT REFERENCES ledger_books(id),
    name TEXT NOT NULL CHECK(length(name) BETWEEN 1 AND 160),
    investment_kind TEXT NOT NULL CHECK(investment_kind IN ('PASSIVE','BUSINESS')),
    ownership_bps INTEGER NOT NULL CHECK(ownership_bps BETWEEN 1 AND 10000),
    ledger_scope TEXT NOT NULL CHECK(ledger_scope IN ('WHOLE_ENTITY','OWNERS_SHARE')),
    start_epoch_day INTEGER NOT NULL,
    status TEXT NOT NULL CHECK(status IN ('ACTIVE','EXITED','ARCHIVED')),
    created_at_millis INTEGER NOT NULL,
    updated_at_millis INTEGER NOT NULL,
    deleted_at_millis INTEGER,
    CHECK((investment_kind = 'BUSINESS') = (business_book_id IS NOT NULL))
);
CREATE INDEX idx_investments_owner_status ON investments(personal_book_id, status);

CREATE TABLE investment_valuations (
    id TEXT NOT NULL PRIMARY KEY,
    investment_id TEXT NOT NULL REFERENCES investments(id),
    effective_epoch_day INTEGER NOT NULL,
    stake_value_minor INTEGER NOT NULL CHECK(stake_value_minor >= 0),
    currency_code TEXT NOT NULL REFERENCES currency_units(code),
    source TEXT NOT NULL DEFAULT '' CHECK(length(source) <= 120),
    note TEXT NOT NULL DEFAULT '' CHECK(length(note) <= 2000),
    created_at_millis INTEGER NOT NULL,
    updated_at_millis INTEGER NOT NULL,
    deleted_at_millis INTEGER
);
CREATE INDEX idx_investment_valuations_date ON investment_valuations(investment_id, effective_epoch_day);

CREATE TABLE investment_entries (
    id TEXT NOT NULL PRIMARY KEY,
    investment_id TEXT NOT NULL REFERENCES investments(id),
    entry_type TEXT NOT NULL CHECK(entry_type IN (
        'CONTRIBUTION','PURCHASE','SALE','DIVIDEND','DISTRIBUTION','OWNER_SALARY',
        'BUSINESS_INCOME','BUSINESS_EXPENSE','FEE','WITHDRAWAL','ADJUSTMENT'
    )),
    amount_minor INTEGER NOT NULL CHECK(amount_minor > 0),
    currency_code TEXT NOT NULL REFERENCES currency_units(code),
    business_epoch_day INTEGER NOT NULL,
    minute_of_day INTEGER CHECK(minute_of_day IS NULL OR minute_of_day BETWEEN 0 AND 1439),
    recorded_at_millis INTEGER NOT NULL,
    zone_id TEXT NOT NULL,
    personal_account_id TEXT REFERENCES financial_accounts(id),
    business_account_id TEXT REFERENCES financial_accounts(id),
    category_id TEXT REFERENCES categories(id),
    journal_entry_ids_json TEXT NOT NULL,
    cross_book_link_id TEXT REFERENCES cross_book_links(id),
    note TEXT NOT NULL DEFAULT '' CHECK(length(note) <= 2000),
    created_at_millis INTEGER NOT NULL,
    updated_at_millis INTEGER NOT NULL,
    deleted_at_millis INTEGER
);
CREATE INDEX idx_investment_entries_date ON investment_entries(investment_id, business_epoch_day, recorded_at_millis);

CREATE TABLE finance_groups (
    id TEXT NOT NULL PRIMARY KEY,
    book_id TEXT NOT NULL UNIQUE REFERENCES ledger_books(id),
    name TEXT NOT NULL CHECK(length(name) BETWEEN 1 AND 120),
    created_at_millis INTEGER NOT NULL,
    updated_at_millis INTEGER NOT NULL,
    deleted_at_millis INTEGER
);

CREATE TABLE group_members (
    id TEXT NOT NULL PRIMARY KEY,
    group_id TEXT NOT NULL REFERENCES finance_groups(id),
    user_id TEXT NOT NULL,
    role TEXT NOT NULL CHECK(role IN ('OWNER','ADMIN','MEMBER')),
    display_name TEXT NOT NULL CHECK(length(display_name) BETWEEN 1 AND 120),
    joined_at_millis INTEGER NOT NULL,
    left_at_millis INTEGER,
    UNIQUE(group_id, user_id)
);
CREATE INDEX idx_group_members_active ON group_members(group_id, left_at_millis);

CREATE TABLE shared_entries (
    id TEXT NOT NULL PRIMARY KEY,
    group_id TEXT NOT NULL REFERENCES finance_groups(id),
    direction TEXT NOT NULL CHECK(direction IN ('INCOME','EXPENSE')),
    payer_member_id TEXT NOT NULL REFERENCES group_members(id),
    amount_minor INTEGER NOT NULL CHECK(amount_minor > 0),
    currency_code TEXT NOT NULL REFERENCES currency_units(code),
    category_id TEXT NOT NULL REFERENCES categories(id),
    business_epoch_day INTEGER NOT NULL,
    minute_of_day INTEGER CHECK(minute_of_day IS NULL OR minute_of_day BETWEEN 0 AND 1439),
    recorded_at_millis INTEGER NOT NULL,
    zone_id TEXT NOT NULL,
    title TEXT NOT NULL CHECK(length(title) BETWEEN 1 AND 160),
    note TEXT NOT NULL DEFAULT '' CHECK(length(note) <= 2000),
    journal_entry_id TEXT NOT NULL UNIQUE REFERENCES journal_entries(id),
    created_at_millis INTEGER NOT NULL,
    updated_at_millis INTEGER NOT NULL,
    deleted_at_millis INTEGER
);
CREATE INDEX idx_shared_entries_group_date ON shared_entries(group_id, business_epoch_day, direction);

CREATE TABLE shared_splits (
    id TEXT NOT NULL PRIMARY KEY,
    shared_entry_id TEXT NOT NULL REFERENCES shared_entries(id) ON DELETE CASCADE,
    member_id TEXT NOT NULL REFERENCES group_members(id),
    amount_minor INTEGER NOT NULL CHECK(amount_minor >= 0),
    currency_code TEXT NOT NULL REFERENCES currency_units(code),
    UNIQUE(shared_entry_id, member_id)
);

CREATE TABLE settlements (
    id TEXT NOT NULL PRIMARY KEY,
    group_id TEXT NOT NULL REFERENCES finance_groups(id),
    from_member_id TEXT NOT NULL REFERENCES group_members(id),
    to_member_id TEXT NOT NULL REFERENCES group_members(id),
    amount_minor INTEGER NOT NULL CHECK(amount_minor > 0),
    currency_code TEXT NOT NULL REFERENCES currency_units(code),
    business_epoch_day INTEGER NOT NULL,
    minute_of_day INTEGER CHECK(minute_of_day IS NULL OR minute_of_day BETWEEN 0 AND 1439),
    recorded_at_millis INTEGER NOT NULL,
    zone_id TEXT NOT NULL,
    group_journal_entry_id TEXT NOT NULL UNIQUE REFERENCES journal_entries(id),
    personal_journal_entry_id TEXT UNIQUE REFERENCES journal_entries(id),
    created_at_millis INTEGER NOT NULL,
    updated_at_millis INTEGER NOT NULL,
    deleted_at_millis INTEGER,
    CHECK(from_member_id <> to_member_id)
);
CREATE INDEX idx_settlements_group_date ON settlements(group_id, business_epoch_day);

CREATE TABLE attachments (
    id TEXT NOT NULL PRIMARY KEY,
    scope_type TEXT NOT NULL CHECK(scope_type IN ('PERSONAL','GROUP','BUSINESS')),
    scope_id TEXT NOT NULL,
    owner_type TEXT NOT NULL,
    owner_id TEXT NOT NULL,
    file_name TEXT NOT NULL CHECK(length(file_name) BETWEEN 1 AND 240),
    mime_type TEXT NOT NULL CHECK(length(mime_type) BETWEEN 1 AND 120),
    size_bytes INTEGER NOT NULL CHECK(size_bytes BETWEEN 1 AND 5242880),
    sha256_hex TEXT NOT NULL CHECK(length(sha256_hex) = 64),
    storage_key TEXT NOT NULL CHECK(length(storage_key) BETWEEN 1 AND 500),
    encryption_version INTEGER NOT NULL CHECK(encryption_version > 0),
    created_at_millis INTEGER NOT NULL,
    deleted_at_millis INTEGER
);
CREATE INDEX idx_attachments_owner ON attachments(owner_type, owner_id, deleted_at_millis);
CREATE UNIQUE INDEX idx_attachments_storage_key ON attachments(storage_key);

-- Deterministic, rebuildable projection queried by reports and the assistant.
-- It is not monetary truth. Journal-backed facts point to posted entries;
-- non-journal measurements such as valuations point to their domain records.
CREATE TABLE finance_facts (
    id TEXT NOT NULL PRIMARY KEY,
    book_id TEXT NOT NULL REFERENCES ledger_books(id),
    scope_type TEXT NOT NULL CHECK(scope_type IN ('PERSONAL','GROUP','BUSINESS')),
    scope_id TEXT NOT NULL,
    fact_type TEXT NOT NULL,
    business_epoch_day INTEGER NOT NULL,
    minute_of_day INTEGER CHECK(minute_of_day IS NULL OR minute_of_day BETWEEN 0 AND 1439),
    recorded_at_millis INTEGER NOT NULL,
    currency_code TEXT NOT NULL REFERENCES currency_units(code),
    gross_minor INTEGER NOT NULL CHECK(gross_minor >= 0),
    economic_income_minor INTEGER NOT NULL DEFAULT 0 CHECK(economic_income_minor >= 0),
    economic_expense_minor INTEGER NOT NULL DEFAULT 0 CHECK(economic_expense_minor >= 0),
    cash_in_minor INTEGER NOT NULL DEFAULT 0 CHECK(cash_in_minor >= 0),
    cash_out_minor INTEGER NOT NULL DEFAULT 0 CHECK(cash_out_minor >= 0),
    account_delta_minor INTEGER NOT NULL DEFAULT 0,
    account_id TEXT REFERENCES financial_accounts(id),
    category_id TEXT REFERENCES categories(id),
    counterparty_id TEXT REFERENCES counterparties(id),
    transaction_id TEXT REFERENCES transactions(id),
    transfer_id TEXT REFERENCES transfers(id),
    loan_id TEXT REFERENCES loans(id),
    credit_card_account_id TEXT REFERENCES financial_accounts(id),
    schedule_id TEXT REFERENCES payment_schedules(id),
    schedule_occurrence_id TEXT REFERENCES schedule_occurrences(id),
    investment_id TEXT REFERENCES investments(id),
    group_id TEXT REFERENCES finance_groups(id),
    expense_set_id TEXT REFERENCES expense_sets(id),
    title TEXT NOT NULL CHECK(length(title) BETWEEN 1 AND 160),
    merchant_or_counterparty TEXT NOT NULL DEFAULT '' CHECK(length(merchant_or_counterparty) <= 160),
    category_label TEXT NOT NULL DEFAULT '' CHECK(length(category_label) <= 80),
    account_label TEXT NOT NULL DEFAULT '' CHECK(length(account_label) <= 120),
    tags_json TEXT NOT NULL DEFAULT '[]',
    searchable_terms_json TEXT NOT NULL DEFAULT '[]',
    evidence_journal_ids_json TEXT NOT NULL DEFAULT '[]',
    evidence_record_ids_json TEXT NOT NULL DEFAULT '[]',
    projection_version INTEGER NOT NULL CHECK(projection_version > 0)
);
CREATE TABLE finance_fact_accounts (
    fact_id TEXT NOT NULL REFERENCES finance_facts(id) ON DELETE CASCADE,
    account_id TEXT NOT NULL REFERENCES financial_accounts(id),
    relationship TEXT NOT NULL CHECK(relationship IN ('PRIMARY','SOURCE','DESTINATION','RELATED')),
    PRIMARY KEY(fact_id, account_id, relationship)
);
CREATE INDEX idx_finance_fact_accounts_account ON finance_fact_accounts(account_id, fact_id);
CREATE INDEX idx_finance_facts_scope_date ON finance_facts(scope_type, scope_id, business_epoch_day);
CREATE INDEX idx_finance_facts_book_type_date ON finance_facts(book_id, fact_type, business_epoch_day);
CREATE INDEX idx_finance_facts_account_date ON finance_facts(account_id, business_epoch_day);
CREATE INDEX idx_finance_facts_category_date ON finance_facts(category_id, business_epoch_day);
CREATE INDEX idx_finance_facts_loan_date ON finance_facts(loan_id, business_epoch_day);
CREATE INDEX idx_finance_facts_schedule_date ON finance_facts(schedule_id, business_epoch_day);
CREATE INDEX idx_finance_facts_investment_date ON finance_facts(investment_id, business_epoch_day);
CREATE INDEX idx_finance_facts_group_date ON finance_facts(group_id, business_epoch_day);

CREATE TABLE sync_outbox (
    operation_id TEXT NOT NULL PRIMARY KEY,
    command_version INTEGER NOT NULL CHECK(command_version > 0),
    entity_type TEXT NOT NULL,
    entity_id TEXT NOT NULL,
    scope_type TEXT NOT NULL CHECK(scope_type IN ('PERSONAL','GROUP','BUSINESS')),
    scope_id TEXT NOT NULL,
    action TEXT NOT NULL CHECK(action IN ('UPSERT','DELETE','REVERSE')),
    base_entity_version INTEGER,
    payload_json TEXT,
    payload_sha256_hex TEXT NOT NULL CHECK(length(payload_sha256_hex) = 64),
    status TEXT NOT NULL CHECK(status IN ('PENDING','IN_FLIGHT','ACCEPTED','CONFLICT','FAILED')),
    attempt_count INTEGER NOT NULL DEFAULT 0 CHECK(attempt_count >= 0),
    last_error_code TEXT,
    created_at_millis INTEGER NOT NULL,
    updated_at_millis INTEGER NOT NULL,
    next_attempt_at_millis INTEGER
);
CREATE INDEX idx_sync_outbox_status ON sync_outbox(status, next_attempt_at_millis, created_at_millis);
CREATE UNIQUE INDEX idx_sync_outbox_entity_pending ON sync_outbox(scope_type, scope_id, entity_type, entity_id)
    WHERE status IN ('PENDING','IN_FLIGHT');

CREATE TABLE sync_cursors (
    scope_type TEXT NOT NULL,
    scope_id TEXT NOT NULL,
    last_server_sequence INTEGER NOT NULL CHECK(last_server_sequence >= 0),
    updated_at_millis INTEGER NOT NULL,
    PRIMARY KEY(scope_type, scope_id)
);

CREATE TABLE entity_versions (
    scope_type TEXT NOT NULL,
    scope_id TEXT NOT NULL,
    entity_type TEXT NOT NULL,
    entity_id TEXT NOT NULL,
    server_version INTEGER NOT NULL CHECK(server_version > 0),
    updated_at_millis INTEGER NOT NULL,
    PRIMARY KEY(scope_type, scope_id, entity_type, entity_id)
);

CREATE TABLE sync_conflicts (
    id TEXT NOT NULL PRIMARY KEY,
    operation_id TEXT NOT NULL REFERENCES sync_outbox(operation_id),
    local_payload_json TEXT,
    remote_payload_json TEXT,
    local_base_version INTEGER,
    remote_version INTEGER NOT NULL,
    state TEXT NOT NULL CHECK(state IN ('OPEN','RESOLVED_LOCAL','RESOLVED_REMOTE','RESOLVED_MERGED')),
    created_at_millis INTEGER NOT NULL,
    resolved_at_millis INTEGER
);
CREATE INDEX idx_sync_conflicts_state ON sync_conflicts(state, created_at_millis);

CREATE TABLE entity_tombstones (
    scope_type TEXT NOT NULL,
    scope_id TEXT NOT NULL,
    entity_type TEXT NOT NULL,
    entity_id TEXT NOT NULL,
    final_version INTEGER NOT NULL,
    deleted_at_millis INTEGER NOT NULL,
    retain_until_millis INTEGER NOT NULL,
    PRIMARY KEY(scope_type, scope_id, entity_type, entity_id)
);
CREATE INDEX idx_entity_tombstones_retention ON entity_tombstones(retain_until_millis);

CREATE TABLE action_receipts (
    command_id TEXT NOT NULL PRIMARY KEY,
    command_type TEXT NOT NULL,
    command_version INTEGER NOT NULL CHECK(command_version > 0),
    request_sha256_hex TEXT NOT NULL CHECK(length(request_sha256_hex) = 64),
    state TEXT NOT NULL CHECK(state IN ('COMMITTED_LOCAL','SYNCED','REVERSED','REJECTED')),
    result_json TEXT NOT NULL,
    affected_entity_ids_json TEXT NOT NULL,
    affected_journal_entry_ids_json TEXT NOT NULL,
    reversal_command_id TEXT REFERENCES action_receipts(command_id),
    created_at_millis INTEGER NOT NULL,
    updated_at_millis INTEGER NOT NULL
);

CREATE TABLE migration_checkpoints (
    migration_name TEXT NOT NULL PRIMARY KEY,
    phase TEXT NOT NULL,
    status TEXT NOT NULL CHECK(status IN ('PENDING','RUNNING','VERIFIED','FAILED','ROLLED_BACK')),
    last_entity_type TEXT,
    last_entity_id TEXT,
    source_count INTEGER NOT NULL DEFAULT 0,
    target_count INTEGER NOT NULL DEFAULT 0,
    source_sha256_hex TEXT,
    target_sha256_hex TEXT,
    error_code TEXT,
    updated_at_millis INTEGER NOT NULL
);

CREATE TABLE finance_schema_metadata (
    singleton_id INTEGER NOT NULL PRIMARY KEY CHECK(singleton_id = 1),
    contract_version INTEGER NOT NULL CHECK(contract_version > 0),
    projection_version INTEGER NOT NULL CHECK(projection_version > 0),
    created_at_millis INTEGER NOT NULL,
    updated_at_millis INTEGER NOT NULL
);
