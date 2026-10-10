-- Run only against the selected Quran Garden project after schema.sql.
-- Every fixture and encrypted write below is rolled back, including temporary Auth users/sessions.
begin;
set local plpgsql.check_asserts = on;

do $$
begin
    assert not has_table_privilege('anon', 'qg_private.encrypted_family_snapshots', 'SELECT,INSERT,UPDATE,DELETE');
    assert not has_table_privilege('authenticated', 'qg_private.encrypted_family_snapshots', 'INSERT,UPDATE,DELETE');
    assert not has_table_privilege('authenticated', 'qg_private.encrypted_family_snapshots', 'SELECT');
    assert not has_function_privilege('anon', 'public.qg_read_snapshot()', 'EXECUTE');
    assert not has_function_privilege('anon', 'public.qg_remote_family()', 'EXECUTE');
    assert not has_function_privilege('anon', 'public.qg_put_snapshot(uuid,bytea,bigint)', 'EXECUTE');
    assert not has_function_privilege('anon', 'public.qg_delete_parent_account(uuid)', 'EXECUTE');
    assert has_function_privilege('authenticated', 'public.qg_read_snapshot()', 'EXECUTE');
    assert has_function_privilege('authenticated', 'public.qg_remote_family()', 'EXECUTE');
    assert has_function_privilege('authenticated', 'public.qg_put_snapshot(uuid,bytea,bigint)', 'EXECUTE');
    assert has_function_privilege('authenticated', 'public.qg_delete_parent_account(uuid)', 'EXECUTE');
    assert (select relrowsecurity from pg_class where oid = 'qg_private.encrypted_family_snapshots'::regclass);
    assert not (select prosecdef from pg_proc where oid = 'public.qg_read_snapshot()'::regprocedure);
    assert not (select prosecdef from pg_proc where oid = 'public.qg_put_snapshot(uuid,bytea,bigint)'::regprocedure);
    assert not (select prosecdef from pg_proc where oid = 'public.qg_delete_parent_account(uuid)'::regprocedure);
end;
$$;

create temporary table qg_sync_test_ids as select gen_random_uuid() as parent_a, gen_random_uuid() as parent_b,
    gen_random_uuid() as parent_c,
    gen_random_uuid() as anonymous_user, gen_random_uuid() as session_a, gen_random_uuid() as session_b,
    gen_random_uuid() as session_c, gen_random_uuid() as session_a_other,
    gen_random_uuid() as session_anonymous, gen_random_uuid() as family_a, gen_random_uuid() as family_b;
grant select on qg_sync_test_ids to authenticated;

insert into auth.users(id, aud, role, email, is_anonymous, email_confirmed_at, created_at, updated_at)
select parent_a, 'authenticated', 'authenticated', parent_a::text || '@qg-rollback.invalid', false, now(), now(), now()
    from qg_sync_test_ids
union all
select parent_b, 'authenticated', 'authenticated', parent_b::text || '@qg-rollback.invalid', false, now(), now(), now()
    from qg_sync_test_ids
union all
select parent_c, 'authenticated', 'authenticated', parent_c::text || '@qg-rollback.invalid', false, now(), now(), now()
    from qg_sync_test_ids
union all
select anonymous_user, 'authenticated', 'authenticated', null, true, null, now(), now()
    from qg_sync_test_ids;
insert into auth.sessions(id, user_id, created_at, updated_at)
select session_a, parent_a, now(), now() from qg_sync_test_ids
union all select session_b, parent_b, now(), now() from qg_sync_test_ids
union all select session_c, parent_c, now(), now() from qg_sync_test_ids
union all select session_a_other, parent_a, now(), now() from qg_sync_test_ids
union all select session_anonymous, anonymous_user, now(), now() from qg_sync_test_ids;

set local role authenticated;
select set_config('request.jwt.claims', jsonb_build_object('sub', parent_a, 'role', 'authenticated',
    'is_anonymous', false, 'session_id', session_a)::text, true) from qg_sync_test_ids;
do $$
declare f uuid := (select family_a from qg_sync_test_ids); r jsonb;
    original bytea := decode('514745310000000100033450' || repeat('01',52),'hex');
begin
    assert public.qg_read_snapshot() is null;
    assert public.qg_remote_family() is null;
    r := public.qg_put_snapshot(f, original, null);
    assert r = '{"status":"written","revision":"1"}'::jsonb;
    assert public.qg_remote_family()->>'family_id' = f::text;
    assert public.qg_put_snapshot(f, decode('514745310000000100033450' || repeat('02',52),'hex'), null)->>'status' = 'conflict';
    assert public.qg_put_snapshot(f, decode('514745310000000100033450' || repeat('03',52),'hex'), 9)->>'status' = 'conflict';
    assert public.qg_read_snapshot()->>'payload' = '\x' || encode(original,'hex');
    assert public.qg_put_snapshot(f, decode('514745310000000100033450' || repeat('02',52),'hex'), 1) = '{"status":"written","revision":"2"}'::jsonb;
    assert public.qg_put_snapshot(f, decode('514745310000000100033450' || repeat('03',52),'hex'), 1)->>'status' = 'conflict';
    assert public.qg_read_snapshot()->>'revision' = '2';
    assert public.qg_put_snapshot((select family_b from qg_sync_test_ids), original, 2)->>'status' = 'family_mismatch';
    begin
        perform public.qg_put_snapshot(f, decode(repeat('01',63),'hex'), 2);
        raise exception 'Short payload was accepted';
    exception when invalid_parameter_value then null;
    end;
    begin
        perform public.qg_put_snapshot(f, decode(repeat('01',64),'hex'), 2);
        raise exception 'Plaintext or unrecognized envelope was accepted';
    exception when invalid_parameter_value then null;
    end;
    begin
        perform public.qg_put_snapshot(f, decode('514745310000000200033450' || repeat('01',52),'hex'), 2);
        raise exception 'Unknown encryption version was accepted';
    exception when invalid_parameter_value then null;
    end;
    begin
        perform public.qg_put_snapshot(f, decode('514745310000000100000001' || repeat('01',52),'hex'), 2);
        raise exception 'Weak KDF envelope was accepted';
    exception when invalid_parameter_value then null;
    end;
    begin
        update qg_private.encrypted_family_snapshots set revision = revision + 1;
        raise exception 'Direct write bypassed CAS';
    exception when insufficient_privilege then null;
    end;
    begin
        delete from auth.users where id = (select parent_a from qg_sync_test_ids);
        raise exception 'Direct Auth account deletion was authorized';
    exception when insufficient_privilege then null;
    end;
end;
$$;

-- A second parent cannot see or adopt the first parent's immutable family UUID.
select set_config('request.jwt.claims', jsonb_build_object('sub', parent_b, 'role', 'authenticated',
    'is_anonymous', false, 'session_id', session_b)::text, true) from qg_sync_test_ids;
do $$
begin
    assert public.qg_read_snapshot() is null;
    begin
        perform public.qg_put_snapshot((select family_a from qg_sync_test_ids), decode('514745310000000100033450' || repeat('01',52),'hex'), null);
        raise exception 'Family taken over by another account';
    exception when insufficient_privilege then null;
    end;
    assert public.qg_put_snapshot((select family_b from qg_sync_test_ids), decode('514745310000000100033450' || repeat('01',52),'hex'), null)->>'status' = 'written';
    assert public.qg_read_snapshot()->>'family_id' = (select family_b::text from qg_sync_test_ids);
end;
$$;

-- Anonymous Auth users also have the authenticated role, but cannot access family backups.
select set_config('request.jwt.claims', jsonb_build_object('sub', anonymous_user, 'role', 'authenticated',
    'is_anonymous', true, 'session_id', session_anonymous)::text, true) from qg_sync_test_ids;
do $$
begin
    begin
        perform public.qg_read_snapshot();
        raise exception 'Anonymous account was authorized';
    exception when insufficient_privilege then null;
    end;
    begin
        perform public.qg_remote_family();
        raise exception 'Anonymous account read owner metadata';
    exception when insufficient_privilege then null;
    end;
    begin
        perform public.qg_put_snapshot((select family_a from qg_sync_test_ids),
            decode('514745310000000100033450' || repeat('01',52),'hex'), 2);
        raise exception 'Anonymous account wrote an encrypted backup';
    exception when insufficient_privilege then null;
    end;
    begin
        perform public.qg_delete_parent_account(null);
        raise exception 'Anonymous account deletion was authorized';
    exception when insufficient_privilege then null;
    end;
end;
$$;

-- Auth's user row independently disallows anonymous accounts even if a claim is absent/false.
select set_config('request.jwt.claims', jsonb_build_object('sub', anonymous_user, 'role', 'authenticated',
    'is_anonymous', false, 'session_id', session_anonymous)::text, true) from qg_sync_test_ids;
do $$
begin
    begin
        perform public.qg_read_snapshot();
        raise exception 'Anonymous Auth user bypassed the database identity check';
    exception when insufficient_privilege then null;
    end;
    begin
        perform public.qg_delete_parent_account(null);
        raise exception 'Anonymous Auth user bypassed account deletion checks';
    exception when insufficient_privilege then null;
    end;
end;
$$;

-- Revoke a previously successful real fixture session. The same still-unexpired JWT claims
-- must immediately lose read, metadata and write access; all fixture mutations roll back.
reset role;
delete from auth.sessions where id = (select session_a from qg_sync_test_ids);
set local role authenticated;
select set_config('request.jwt.claims', jsonb_build_object('sub', parent_a, 'role', 'authenticated',
    'is_anonymous', false, 'session_id', session_a)::text, true) from qg_sync_test_ids;
do $$
begin
    begin
        perform public.qg_read_snapshot();
        raise exception 'Revoked session was authorized';
    exception when insufficient_privilege then null;
    end;
    begin
        perform public.qg_remote_family();
        raise exception 'Revoked session read owner metadata';
    exception when insufficient_privilege then null;
    end;
    begin
        perform public.qg_put_snapshot((select family_a from qg_sync_test_ids),
            decode('514745310000000100033450' || repeat('03',52),'hex'), 2);
        raise exception 'Revoked session wrote an encrypted backup';
    exception when insufficient_privilege then null;
    end;
    begin
        perform public.qg_delete_parent_account((select family_a from qg_sync_test_ids));
        raise exception 'Revoked session deleted the parent account';
    exception when insufficient_privilege then null;
    end;
end;
$$;

-- Revoking parent A's device session does not remove parent B's account or backup.
select set_config('request.jwt.claims', jsonb_build_object('sub', parent_b, 'role', 'authenticated',
    'is_anonymous', false, 'session_id', session_b)::text, true) from qg_sync_test_ids;
do $$
begin
    assert public.qg_read_snapshot()->>'family_id' = (select family_b::text from qg_sync_test_ids);
    assert public.qg_read_snapshot()->>'revision' = '1';
end;
$$;
reset role;

-- Deletion is separately authorized with the original immutable family UUID. Restore only
-- this rollback fixture's revoked session so the destructive RPC can be checked as its owner.
insert into auth.sessions(id, user_id, created_at, updated_at)
select session_a, parent_a, now(), now() from qg_sync_test_ids;
set local role authenticated;
select set_config('request.jwt.claims', jsonb_build_object('sub', parent_a, 'role', 'authenticated',
    'is_anonymous', false, 'session_id', session_a)::text, true) from qg_sync_test_ids;
do $$
begin
    begin
        perform public.qg_delete_parent_account((select family_b from qg_sync_test_ids));
        raise exception 'Different family confirmation deleted the account';
    exception when insufficient_privilege then null;
    end;
    begin
        perform public.qg_delete_parent_account(null);
        raise exception 'Missing family confirmation deleted an uploaded family';
    exception when insufficient_privilege then null;
    end;
    assert public.qg_read_snapshot()->>'family_id' = (select family_a::text from qg_sync_test_ids);
    assert public.qg_delete_parent_account((select family_a from qg_sync_test_ids)) = '{"deleted":true}'::jsonb;
    begin
        perform public.qg_read_snapshot();
        raise exception 'Deleted account retained backup access';
    exception when insufficient_privilege then null;
    end;
    begin
        perform public.qg_delete_parent_account((select family_a from qg_sync_test_ids));
        raise exception 'Deleted account retained its session authority';
    exception when insufficient_privilege then null;
    end;
end;
$$;
reset role;
do $$
begin
    assert not exists (select 1 from auth.users where id = (select parent_a from qg_sync_test_ids));
    assert not exists (select 1 from auth.sessions where user_id = (select parent_a from qg_sync_test_ids));
    assert not exists (select 1 from qg_private.encrypted_family_snapshots where owner_id = (select parent_a from qg_sync_test_ids));
    assert exists (select 1 from auth.users where id = (select parent_b from qg_sync_test_ids));
    assert exists (select 1 from auth.sessions where id = (select session_b from qg_sync_test_ids));
    assert exists (select 1 from qg_private.encrypted_family_snapshots where owner_id = (select parent_b from qg_sync_test_ids));
end;
$$;
set local role authenticated;
select set_config('request.jwt.claims', jsonb_build_object('sub', parent_b, 'role', 'authenticated',
    'is_anonymous', false, 'session_id', session_b)::text, true) from qg_sync_test_ids;
do $$
begin
    assert public.qg_read_snapshot()->>'family_id' = (select family_b::text from qg_sync_test_ids);
end;
$$;

-- A permanent parent who never uploaded a snapshot must also be able to delete their account.
select set_config('request.jwt.claims', jsonb_build_object('sub', parent_c, 'role', 'authenticated',
    'is_anonymous', false, 'session_id', session_c)::text, true) from qg_sync_test_ids;
do $$
begin
    assert public.qg_remote_family() is null;
    assert public.qg_delete_parent_account(null) = '{"deleted":true}'::jsonb;
end;
$$;
reset role;
do $$
begin
    assert not exists (select 1 from auth.users where id = (select parent_c from qg_sync_test_ids));
    assert not exists (select 1 from auth.sessions where user_id = (select parent_c from qg_sync_test_ids));
end;
$$;
rollback;
