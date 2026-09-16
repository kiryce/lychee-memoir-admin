CREATE TABLE IF NOT EXISTS public.reward_policy (
 id integer PRIMARY KEY CHECK(id=1), registration_bonus integer NOT NULL CHECK(registration_bonus BETWEEN 0 AND 1000000),
 daily_login_reward integer NOT NULL CHECK(daily_login_reward BETWEEN 0 AND 1000000),
 version bigint NOT NULL DEFAULT 1, cutover_at timestamp NOT NULL DEFAULT (CURRENT_TIMESTAMP AT TIME ZONE 'Asia/Shanghai'),
 updated_at timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP
);
INSERT INTO public.reward_policy(id,registration_bonus,daily_login_reward) VALUES(1,1000,100) ON CONFLICT DO NOTHING;
CREATE TABLE IF NOT EXISTS public.reward_policy_audit (
 id bigserial PRIMARY KEY, actor varchar(120) NOT NULL, before_json jsonb NOT NULL, after_json jsonb NOT NULL,
 created_at timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE TABLE IF NOT EXISTS public.registration_reward_receipt (
 user_id bigint PRIMARY KEY, amount integer NOT NULL, ledger_id bigint,
 created_at timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE TABLE IF NOT EXISTS public.registration_backfill_batch (
 batch_id varchar(64) PRIMARY KEY, cutoff_at timestamp NOT NULL, target_amount integer NOT NULL CHECK(target_amount=1000),
 created_at timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE TABLE IF NOT EXISTS public.registration_backfill_item (
 batch_id varchar(64) NOT NULL REFERENCES public.registration_backfill_batch(batch_id), user_id bigint NOT NULL,
 historical_amount bigint NOT NULL, amount integer NOT NULL, status varchar(24) NOT NULL DEFAULT 'PENDING', ledger_id bigint,
 actual_amount integer, completed_at timestamptz, PRIMARY KEY(batch_id,user_id)
);
ALTER TABLE registration_backfill_item ADD COLUMN IF NOT EXISTS actual_amount integer;
ALTER TABLE registration_backfill_item ADD COLUMN IF NOT EXISTS before_permanent integer;
ALTER TABLE registration_backfill_item ADD COLUMN IF NOT EXISTS after_permanent integer;
ALTER TABLE registration_backfill_item ADD COLUMN IF NOT EXISTS after_total integer;
