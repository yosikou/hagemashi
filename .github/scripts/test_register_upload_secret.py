import contextlib
import importlib.util
import io
import json
from pathlib import Path
import tempfile
import unittest
from unittest.mock import call, patch


SCRIPT = Path(__file__).resolve().parents[2] / "scripts" / "register-upload-secret.py"
spec = importlib.util.spec_from_file_location("register_upload_secret", SCRIPT)
registration = importlib.util.module_from_spec(spec)
spec.loader.exec_module(registration)


class RegisterUploadSecretTest(unittest.TestCase):
    environment_list = [
        "gh", "secret", "list", "--repo", registration.REPO,
        "--env", registration.ENVIRONMENT, "--json", "name",
    ]
    repository_list = ["gh", "secret", "list", "--repo", registration.REPO, "--json", "name"]
    legacy_secret = json.dumps([{"name": registration.SECRET}]).encode()

    def test_repository_secret_without_backup_stops_before_generating_or_registering_key(self):
        with tempfile.TemporaryDirectory() as home:
            with (
                patch.object(registration.Path, "home", return_value=Path(home)),
                patch.object(registration.os, "umask"),
                patch.object(registration.shutil, "which", return_value="/synthetic/tool"),
                patch.dict(registration.os.environ, {"GITHUB_ACTIONS": ""}),
                patch.object(registration, "command", side_effect=[b"[]", self.legacy_secret]) as commands,
            ):
                with self.assertRaisesRegex(SystemExit, "既存のアップロード鍵の復旧用ファイル"):
                    registration.main()

            self.assertEqual([call(self.environment_list), call(self.repository_list)], commands.call_args_list)
            self.assertFalse((Path(home) / ".local").exists())

    def test_repository_secret_with_backup_registers_the_existing_key_in_release_environment(self):
        with tempfile.TemporaryDirectory() as home:
            backup = Path(home) / ".local/share/hagemashi-upload-signing/upload-signing-bundle.json"
            backup.parent.mkdir(parents=True)
            bundle = {
                "purpose": "play-upload",
                "alias": registration.ALIAS,
                "keystore": "synthetic-private-keystore",
                "password": "synthetic-private-password",
                "certificateSha256": "0" * 64,
            }
            backup.write_text(json.dumps(bundle))
            output = io.StringIO()
            with (
                patch.object(registration.Path, "home", return_value=Path(home)),
                patch.object(registration.os, "umask"),
                patch.object(registration.shutil, "which", return_value="/synthetic/tool"),
                patch.dict(registration.os.environ, {"GITHUB_ACTIONS": ""}),
                patch.object(registration, "command", side_effect=[b"[]", self.legacy_secret, b""]) as commands,
                contextlib.redirect_stdout(output),
            ):
                registration.main()

            set_secret = [
                "gh", "secret", "set", registration.SECRET,
                "--repo", registration.REPO, "--env", registration.ENVIRONMENT,
            ]
            self.assertEqual(
                [call(self.environment_list), call(self.repository_list), call(set_secret, input=json.dumps(bundle).encode())],
                commands.call_args_list,
            )
            self.assertNotIn(bundle["keystore"], output.getvalue())
            self.assertNotIn(bundle["password"], output.getvalue())
            self.assertIn(bundle["certificateSha256"], output.getvalue())


if __name__ == "__main__":
    unittest.main()
