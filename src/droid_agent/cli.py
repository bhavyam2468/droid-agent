"""CLI entrypoint for droid-agent."""

from __future__ import annotations

import argparse
import sys

from droid_agent.a11y import format_elements_for_llm, parse_ui_tree
from droid_agent.adb import ADBController, ADBError
from droid_agent.config import Config
from droid_agent.llm import OpenRouterClient
from droid_agent.pipeline import DroidPipeline


def build_parser() -> argparse.ArgumentParser:
    parser = argparse.ArgumentParser(
        prog="droid-agent",
        description="Accessibility-tree Android UI automation with Decisions + Keyboard LLMs via OpenRouter.",
    )
    parser.add_argument(
        "goal",
        nargs="?",
        help="Goal for the agent (e.g., 'Book an Uber ride to the airport').",
    )
    parser.add_argument(
        "--check-adb",
        action="store_true",
        help="Verify ADB/Waydroid connection and list installed apps, then exit.",
    )
    parser.add_argument(
        "--dump-ui",
        action="store_true",
        help="Dump and print the parsed accessibility tree of the current screen, then exit.",
    )
    parser.add_argument(
        "--serial",
        help="Override ADB device serial (default: auto-detect Waydroid).",
    )
    parser.add_argument(
        "--max-steps",
        type=int,
        help="Override max pipeline steps.",
    )
    return parser


def main(argv: list[str] | None = None) -> int:
    parser = build_parser()
    args = parser.parse_args(argv)
    config = Config.from_env()

    serial = args.serial or config.adb_serial
    adb = ADBController(serial=serial)

    try:
        if args.check_adb:
            connected = adb.ensure_connected()
            app = adb.get_current_app()
            apps = adb.list_installed_apps()
            print(f"Connected: {connected}")
            print(f"Foreground app: {app}")
            print(f"Installed apps ({len(apps)}):")
            for item in apps[:30]:
                print(f"  - {item.name}: {item.package}")
            return 0

        if args.dump_ui:
            adb.ensure_connected()
            xml_str = adb.dump_ui_xml()
            elements = parse_ui_tree(xml_str)
            print(f"Foreground app: {adb.get_current_app()}")
            print(format_elements_for_llm(elements))
            return 0

        if not args.goal:
            parser.print_help()
            return 2

        llm = OpenRouterClient(config)
        try:
            pipeline = DroidPipeline(
                adb=adb,
                llm=llm,
                max_steps=args.max_steps or config.max_steps,
                step_delay=config.step_delay,
            )
            result = pipeline.run(args.goal)
        finally:
            llm.close()

        print(f"\n=== RESULT ({'SUCCESS' if result.success else 'FAILED'}) ===")
        print(f"Steps: {result.steps_taken}")
        print(f"Summary: {result.summary}")
        return 0 if result.success else 1

    except (ADBError, ValueError, RuntimeError) as exc:
        print(f"Error: {exc}", file=sys.stderr)
        return 1


if __name__ == "__main__":
    raise SystemExit(main())
