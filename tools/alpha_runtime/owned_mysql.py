"""Create and close a disposable local MySQL fixture for developer commands."""
import hashlib
import json
import os
from pathlib import Path
import secrets
import shutil
import socket
import subprocess
import sys
import time

ROOT = Path(__file__).resolve().parents[2]
HISTORICAL = ROOT / "experiments/matching-engine"
ENGINE = ROOT / "experiments/matching-engine-optimized"
BIN = ROOT / "tools/runtime-dependencies/mysql-8.4.8-winx64/bin"
sys.path.insert(0, str(ROOT / "tools/alpha_runtime"))
from owned_job import Job
from process_ownership import Lease, own_info, same_process



def owned_phase(run, phase, prior, extension=None, minimum_free_gib=41,
                performance_schema=True, buffer_pool_mib=128, minimum_free_bytes=None):
    if extension is None:
        raise ValueError("An explicit developer command is required")
    if minimum_free_bytes is None:
        assert minimum_free_gib >= 40
        minimum_free_bytes = minimum_free_gib * 1024**3
    assert minimum_free_bytes > 0 and shutil.disk_usage(ROOT).free >= minimum_free_bytes
    lease = Lease("optimized-ui-qa")
    try:
        for name in ("OWNER.json", "UI_OWNER.json"):
            marker = ENGINE / "runtime" / name
            if marker.exists():
                owner = json.loads(marker.read_text())
                assert not any(same_process(owner[k]) for k in ("owner", "server", "app") if owner.get(k))
        assert not subprocess.check_output(
            ["powershell", "-NoProfile", "-Command", "(Get-Process mysqld -ErrorAction SilentlyContinue).Id"]
        ).strip(), "Another MySQL process is running"
        for port in (33368, 8088):
            with socket.socket() as probe:
                probe.bind(("127.0.0.1", port))
        run.mkdir(parents=True)
        return execute(run, phase, prior, extension, performance_schema, buffer_pool_mib)
    finally:
        lease.close()


def execute(run, phase, prior, extension, performance_schema=True, buffer_pool_mib=128):
    database_root = prior or run
    data = database_root / "data"
    private = database_root / "private"
    if prior:
        password, token = (private / "identity").read_text().splitlines()
    else:
        private.mkdir()
        data.mkdir()
        password, token = secrets.token_urlsafe(32), secrets.token_urlsafe(32)
        (private / "identity").write_text(password + "\n" + token)
    schema = HISTORICAL / "sql/001_schema.sql"
    fixture = HISTORICAL / "src/test/resources/fixtures.sql"
    server_config = private / "server.cnf"
    server_config.write_text(
        f"[mysqld]\nbasedir={BIN.parent.as_posix()}\ndatadir={data.as_posix()}\n"
        "port=33368\nbind-address=127.0.0.1\nmysqlx=OFF\nskip-log-bin\n"
        f"innodb-buffer-pool-size={buffer_pool_mib * 1024**2}\ninnodb-redo-log-capacity=104857600\n"
        + ("" if performance_schema else "performance-schema=OFF\n"),
        encoding="utf-8",
    )
    client_config = private / "client.cnf"
    client_config.write_text(f"[client]\nhost=127.0.0.1\nport=33368\nuser=root\npassword={password}\n")
    bootstrap = private / "bootstrap.sql"
    bootstrap.write_text(f"ALTER USER 'root'@'localhost' IDENTIFIED BY '{password}';\n")
    defaults = f"--defaults-file={server_config}"
    job = Job()
    server = None
    inputs = fingerprint_inputs()
    (run / "INPUTS.json").write_text(json.dumps(inputs, indent=2))
    print(run, flush=True)
    try:
        if not prior:
            with (run / "initialize.log").open("xb") as log:
                init = subprocess.Popen([str(BIN / "mysqld.exe"), defaults, "--initialize-insecure"],
                                        stdout=log, stderr=subprocess.STDOUT, creationflags=subprocess.CREATE_NO_WINDOW)
                job.add(init)
                assert init.wait(timeout=120) == 0
        with (run / "server.log").open("xb") as log:
            init_args = [] if prior else [f"--init-file={bootstrap}"]
            server = subprocess.Popen([str(BIN / "mysqld.exe"), defaults, *init_args, "--console"],
                                      stdout=log, stderr=subprocess.STDOUT, creationflags=subprocess.CREATE_NO_WINDOW)
        job.add(server)
        (run / "OWNER.json").write_text(json.dumps(
            {"owner": own_info(), "server": own_info(server.pid), "datadir": str(data), "port": 33368}, indent=2))
        deadline = time.monotonic() + 60
        while True:
            try:
                with socket.create_connection(("127.0.0.1", 33368), timeout=1):
                    break
            except OSError:
                assert server.poll() is None and time.monotonic() < deadline
                time.sleep(.5)
        cli = [f"--defaults-file={client_config}", "--get-server-public-key"]

        def sql(statement):
            result = subprocess.run([str(BIN / "mysql.exe"), *cli, "--default-character-set=utf8mb4",
                                     "--batch", "--skip-column-names"], input=statement.encode("utf-8"),
                                    capture_output=True, timeout=90)
            if result.returncode:
                error = result.stderr.decode("utf-8", errors="replace").replace(password, "[redacted]").replace(token, "[redacted]")
                raise RuntimeError(f"Owned fixture SQL failed (exit {result.returncode}): {error}")
            return result.stdout.decode("utf-8").strip()

        ddl, rows = (p.read_text(encoding="utf-8") for p in (schema, fixture))
        insert = ddl + "\n" + rows
        if not prior:
            sql("CREATE DATABASE matching_engine_exp CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;"
            "CREATE DATABASE alpha_matcher_ui_demo CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;"
            + insert + "\n" + insert.replace("matching_engine_exp", "alpha_matcher_ui_demo") + f"""
            CREATE TABLE alpha_matcher_ui_demo.ui_demo_owner (owner_token VARCHAR(128) NOT NULL);
            INSERT INTO alpha_matcher_ui_demo.ui_demo_owner VALUES ('{token}');
            CREATE TABLE alpha_matcher_ui_demo.ui_demo_state (id INT PRIMARY KEY, employee_snapshot MEDIUMBLOB NULL);
            INSERT INTO alpha_matcher_ui_demo.ui_demo_state (id) VALUES (1);
            CREATE USER 'matcher'@'127.0.0.1' IDENTIFIED BY '{password}';
            GRANT ALL ON matching_engine_exp.* TO 'matcher'@'127.0.0.1';
            GRANT SELECT ON performance_schema.* TO 'matcher'@'127.0.0.1';
            CREATE USER 'ui_demo'@'127.0.0.1' IDENTIFIED BY '{password}';
            GRANT SELECT, UPDATE ON alpha_matcher_ui_demo.* TO 'ui_demo'@'127.0.0.1';
        """)
        identity = sql("SELECT @@server_uuid, VERSION(), @@datadir").split("\t")
        assert Path(identity[2]).resolve() == data.resolve()
        fingerprint = {
            "uuid": identity[0], "version": identity[1], "datadir": str(data),
            "schemaSHA256": hashlib.sha256(schema.read_bytes()).hexdigest(),
            "fixtureSHA256": hashlib.sha256(fixture.read_bytes()).hexdigest(),
        }
        if prior:
            assert fingerprint == json.loads((prior / "DATABASE.json").read_text())
        (run / "DATABASE.json").write_text(json.dumps(fingerprint, indent=2))
        jdbc = "jdbc:mysql://127.0.0.1:33368/"
        opts = "?useSSL=false&allowPublicKeyRetrieval=true&connectTimeout=5000&socketTimeout=20000"
        env = dict(os.environ, MATCHING_DB_URL=jdbc + "matching_engine_exp" + opts,
                   MATCHING_DB_USER="matcher", MATCHING_DB_PASSWORD=password,
                   ALPHA_DEMO_OWNER=token, ALPHA_DEMO_PASSWORD=password,
                   MAVEN_OPTS="-Xmx768m -XX:ActiveProcessorCount=4")
        results = extension(run, env, sql, job)
        assert inputs == fingerprint_inputs(), "Inputs or customer table files changed during the run"
        (run / "RESULT.json").write_text(json.dumps(results))
        return max(results.values(), default=0)
    finally:
        try:
            if server is not None and server.poll() is None:
                subprocess.run([str(BIN / "mysqladmin.exe"), f"--defaults-file={client_config}",
                                "--get-server-public-key", "shutdown"], capture_output=True, timeout=40)
                server.wait(timeout=40)
        finally:
            job.close()


def fingerprint_inputs():
    paths = [ROOT / "pom.xml", ENGINE / "pom.xml"]
    paths += [f for tree in (ROOT / "src", ENGINE / "src") for f in tree.rglob("*")
              if f.is_file() and not generated_frontend(f.relative_to(ROOT).as_posix())]
    files = {f.relative_to(ROOT).as_posix(): hashlib.sha256(f.read_bytes()).hexdigest() for f in sorted(paths)}
    customer = ENGINE / "runtime/data/alpha_matcher_ui_demo"
    return {
        "head": subprocess.check_output(["git", "rev-parse", "HEAD"], cwd=ROOT, text=True).strip(),
        "files": files,
        "sourceSHA256": hashlib.sha256(json.dumps(files, sort_keys=True).encode()).hexdigest(),
        "customerTablesSHA256": {name: hashlib.sha256((customer / name).read_bytes()).hexdigest()
                                 for name in ("operation.ibd", "ui_demo_state.ibd") if (customer / name).is_file()},
    }


def generated_frontend(relative):
    return relative.startswith("src/main/frontend/generated/")
