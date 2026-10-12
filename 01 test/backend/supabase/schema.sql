-- Reviewed source DDL, not an invented timestamped migration.
-- Apply once with the remote apply_migration tool on the selected project, then run
-- advisors and verification.sql. Actual remote migration versions are recorded separately.
begin;

create schema if not exists qg_private;
revoke all on schema qg_private from public, anon, authenticated;
grant usage on schema qg_private to authenticated;

create table if not exists qg_private.encrypted_family_snapshots (
    owner_id uuid primary key references auth.users(id) on delete cascade,
    family_id uuid not null unique,
    revision bigint not null default 1 check (revision >= 1),
    payload bytea not null check (octet_length(payload) between 64 and 16777344),
    constraint qg_snapshot_envelope_check check (
        substring(payload from 1 for 12) = decode('514745310000000100033450', 'hex')
    ),
    updated_at timestamptz not null default statement_timestamp()
);
alter table qg_private.encrypted_family_snapshots enable row level security;
revoke all on table qg_private.encrypted_family_snapshots from public, anon, authenticated;

-- Defense in depth even though clients receive no direct table privileges.
create policy qg_snapshot_owner on qg_private.encrypted_family_snapshots
    for all to authenticated
    using ((select auth.uid()) = owner_id and
        coalesce(((select auth.jwt())->>'is_anonymous')::boolean, false) is false)
    with check ((select auth.uid()) = owner_id and
        coalesce(((select auth.jwt())->>'is_anonymous')::boolean, false) is false);

-- Definer code stays outside exposed schemas and has no mutable search_path.
-- No user_metadata, client-supplied owner IDs, or service-role key is trusted.
create or replace function qg_private.current_parent_owner()
returns uuid language plpgsql stable security definer set search_path = '' as $$
declare v_owner uuid := auth.uid();
begin
    if v_owner is null or coalesce((auth.jwt()->>'is_anonymous')::boolean, false) then
        raise exception 'A permanent parent account is required' using errcode = '42501';
    end if;
    -- Access JWTs can outlive logout: only a still-live Auth session may touch backups.
    if not exists (
        select 1 from auth.sessions as s join auth.users as u on u.id = s.user_id
        where s.user_id = v_owner and s.id::text = auth.jwt()->>'session_id'
            and u.is_anonymous is false
    ) then
        raise exception 'The parent session is no longer active' using errcode = '42501';
    end if;
    return v_owner;
end;
$$;
revoke all on function qg_private.current_parent_owner() from public, anon, authenticated;

create or replace function qg_private.read_snapshot()
returns jsonb language plpgsql stable security definer set search_path = '' as $$
declare v_owner uuid := qg_private.current_parent_owner(); v_result jsonb;
begin
    select jsonb_build_object('family_id', s.family_id::text, 'revision', s.revision::text,
        'payload', '\x' || encode(s.payload, 'hex')) into v_result
        from qg_private.encrypted_family_snapshots as s where s.owner_id = v_owner;
    return v_result;
end;
$$;
revoke all on function qg_private.read_snapshot() from public, anon, authenticated;
grant execute on function qg_private.read_snapshot() to authenticated;

create or replace function qg_private.remote_family()
returns jsonb language plpgsql stable security definer set search_path = '' as $$
declare v_owner uuid := qg_private.current_parent_owner(); v_result jsonb;
begin
    select jsonb_build_object('family_id', s.family_id::text) into v_result
        from qg_private.encrypted_family_snapshots as s where s.owner_id = v_owner;
    return v_result;
end;
$$;
revoke all on function qg_private.remote_family() from public, anon, authenticated;
grant execute on function qg_private.remote_family() to authenticated;

create or replace function qg_private.put_snapshot(p_family_id uuid, p_payload bytea, p_expected_revision bigint)
returns jsonb language plpgsql security definer set search_path = '' as $$
declare v_owner uuid := qg_private.current_parent_owner(); v_revision bigint; v_family uuid;
begin
    if p_family_id is null or p_payload is null or octet_length(p_payload) not between 64 and 16777344 or
        substring(p_payload from 1 for 12) <> decode('514745310000000100033450', 'hex') or
        (p_expected_revision is not null and p_expected_revision < 1) then
        raise exception 'Invalid encrypted snapshot' using errcode = '22023';
    end if;
    if p_expected_revision is null then
        begin
            insert into qg_private.encrypted_family_snapshots(owner_id, family_id, payload)
                values (v_owner, p_family_id, p_payload)
                on conflict (owner_id) do nothing returning revision into v_revision;
        exception when unique_violation then
            -- A family UUID owned by another account cannot be adopted or probed.
            raise exception 'The family cannot be stored in this account' using errcode = '42501';
        end;
    else
        update qg_private.encrypted_family_snapshots as s
            set payload = p_payload, revision = s.revision + 1, updated_at = statement_timestamp()
            where s.owner_id = v_owner and s.family_id = p_family_id and s.revision = p_expected_revision
            returning s.revision into v_revision;
    end if;
    if v_revision is not null then
        return jsonb_build_object('status', 'written', 'revision', v_revision::text);
    end if;
    select s.family_id into v_family from qg_private.encrypted_family_snapshots as s where s.owner_id = v_owner;
    if v_family is not null and v_family <> p_family_id then
        return jsonb_build_object('status', 'family_mismatch');
    end if;
    return jsonb_build_object('status', 'conflict');
end;
$$;
revoke all on function qg_private.put_snapshot(uuid, bytea, bigint) from public, anon, authenticated;
grant execute on function qg_private.put_snapshot(uuid, bytea, bigint) to authenticated;

-- Account deletion is a separately confirmed parent action, never ordinary sign-out or sync.
create or replace function qg_private.delete_parent_account(p_family_id uuid)
returns jsonb language plpgsql security definer set search_path = '' as $$
declare v_owner uuid := qg_private.current_parent_owner(); v_family uuid;
begin
    -- Serialize account deletion with first uploads and Auth/user deletion. A snapshot inserted
    -- after a no-backup confirmation cannot race past this user-row lock through its FK.
    perform 1 from auth.users as u where u.id = v_owner and u.is_anonymous is false for update;
    if not found then
        raise exception 'The parent account is no longer active' using errcode = '42501';
    end if;
    perform 1 from auth.sessions as s
        where s.user_id = v_owner and s.id::text = auth.jwt()->>'session_id' for update;
    if not found then
        raise exception 'The parent session is no longer active' using errcode = '42501';
    end if;
    select s.family_id into v_family from qg_private.encrypted_family_snapshots as s
        where s.owner_id = v_owner for update;
    if v_family is not null and (p_family_id is null or v_family <> p_family_id) then
        raise exception 'Confirm the original family before deleting this account' using errcode = '42501';
    end if;
    -- Both private snapshots and Auth sessions reference this exact user with ON DELETE CASCADE.
    -- This operation has no authority over another parent's account or local device data.
    delete from auth.users as u where u.id = v_owner;
    if not found then
        raise exception 'The parent account is no longer active' using errcode = '42501';
    end if;
    return jsonb_build_object('deleted', true);
end;
$$;
revoke all on function qg_private.delete_parent_account(uuid) from public, anon, authenticated;
grant execute on function qg_private.delete_parent_account(uuid) to authenticated;

-- Exposed entry points are invokers; authenticated callers still cannot write the table directly.
create or replace function public.qg_read_snapshot()
returns jsonb language sql stable security invoker set search_path = '' as $$
    select qg_private.read_snapshot();
$$;
create or replace function public.qg_remote_family()
returns jsonb language sql stable security invoker set search_path = '' as $$
    select qg_private.remote_family();
$$;
create or replace function public.qg_put_snapshot(p_family_id uuid, p_payload bytea, p_expected_revision bigint default null)
returns jsonb language sql security invoker set search_path = '' as $$
    select qg_private.put_snapshot(p_family_id, p_payload, p_expected_revision);
$$;
create or replace function public.qg_delete_parent_account(p_family_id uuid)
returns jsonb language sql security invoker set search_path = '' as $$
    select qg_private.delete_parent_account(p_family_id);
$$;
revoke all on function public.qg_read_snapshot() from public, anon, authenticated;
revoke all on function public.qg_remote_family() from public, anon, authenticated;
revoke all on function public.qg_put_snapshot(uuid, bytea, bigint) from public, anon, authenticated;
revoke all on function public.qg_delete_parent_account(uuid) from public, anon, authenticated;
grant execute on function public.qg_read_snapshot() to authenticated;
grant execute on function public.qg_remote_family() to authenticated;
grant execute on function public.qg_put_snapshot(uuid, bytea, bigint) to authenticated;
grant execute on function public.qg_delete_parent_account(uuid) to authenticated;

comment on table qg_private.encrypted_family_snapshots is
    'One opaque AES-GCM family backup per permanent parent account. No PIN, tokens or scripture content.';
commit;
