#!/usr/bin/env python3
"""Does the mechanical part of the Waterfall -> Velocity port: swaps the proxy API calls one for one
so the logic stays the same line for line. The main class, events, config loading and the command base
class are different enough that they were written by hand."""
import re, sys, pathlib

SRC = pathlib.Path(sys.argv[1])   # .../bungee
DST = pathlib.Path(sys.argv[2])   # .../velocity
FILES = sys.argv[3:]

IMPORTS = {
    r'\bPlayer\b': 'com.velocitypowered.api.proxy.Player',
    r'\bRegisteredServer\b': 'com.velocitypowered.api.proxy.server.RegisteredServer',
    r'\bServerConnection\b': 'com.velocitypowered.api.proxy.ServerConnection',
    r'\bScheduledTask\b': 'com.velocitypowered.api.scheduler.ScheduledTask',
    r'\bCommandSource\b': 'com.velocitypowered.api.command.CommandSource',
    r'\bText\.': 'com.greg.rpg.integrated.velocity.util.Text',
    r'\bProxyUtil\.': 'com.greg.rpg.integrated.velocity.util.ProxyUtil',
    r'\bProxyCommand\b': 'com.greg.rpg.integrated.velocity.commands.ProxyCommand',
    r'\bServerInfo\b': 'com.velocitypowered.api.proxy.server.ServerInfo',
}
RECEIVER = r'((?:event\.getPlayer\(\)|\b\w+))'

def call_args(text, start):
    """Index right after the ) that closes the ( at text[start]"""
    depth = 0
    for i in range(start, len(text)):
        if text[i] == '(': depth += 1
        elif text[i] == ')':
            depth -= 1
            if depth == 0: return i + 1
    raise ValueError('unbalanced')

def wrap_optional(text, prefix):
    """prefix(args) -> prefix(args).orElse(null)"""
    out, pos = [], 0
    while True:
        i = text.find(prefix, pos)
        if i < 0: break
        end = call_args(text, i + len(prefix) - 1)
        out.append(text[pos:end]); out.append('.orElse(null)'); pos = end
    out.append(text[pos:])
    return ''.join(out)

def port(text, name):
    text = text.replace('com.greg.rpg.integrated.bungee', 'com.greg.rpg.integrated.velocity')
    text = re.sub(r'^import net\.md_5\.[^\n]*\n', '', text, flags=re.M)
    # players and servers
    text = re.sub(r'\bProxiedPlayer\b', 'Player', text)
    text = text.replace('.getProxy().getServerInfo(', '.getProxy().getServer(')
    text = wrap_optional(text, '.getProxy().getServer(')
    text = wrap_optional(text, '.getProxy().getPlayer(')
    text = re.sub(r'\bServerInfo\b', 'RegisteredServer', text)
    text = re.sub(RECEIVER + r'\.getServer\(\)\.getInfo\(\)\.getName\(\)', r'ProxyUtil.serverName(\1)', text)
    text = re.sub(RECEIVER + r'\.getServer\(\) (!=|==) null', r'ProxyUtil.serverName(\1) \2 null', text)
    text = re.sub(r'\.connect\((\w+)\)', r'.createConnectionRequest(\1).fireAndForget()', text)
    text = re.sub(r'\b(player|p|member|memberx|leader)\.getName\(\)', r'\1.getUsername()', text)
    text = text.replace('.getProxy().getPlayers()', '.getProxy().getAllPlayers()')
    text = text.replace('.getProxy().getServers().keySet()', '.serverNames()')
    text = text.replace('.getProxy().getServers().size()', '.serverNames().size()')
    text = text.replace('.getProxy().getOnlineCount()', '.getProxy().getPlayerCount()')
    text = text.replace('.getPlayers().size()', '.getPlayersConnected().size()')
    # chat
    text = text.replace('new TextComponent(', 'Text.of(')
    # scheduler
    text = re.sub(r'(\bthis\.plugin|\bplugin)\.getProxy\(\)\.getScheduler\(\)\.schedule\((?:this\.plugin|plugin), ', r'\1.schedule(', text)
    # logging: java.util.logging -> slf4j
    text = text.replace('.warning(', '.warn(').replace('.severe(', '.error(')
    # commands
    text = re.sub(r'\bCommandSender\b', 'CommandSource', text)
    text = re.sub(r'extends Command implements TabExecutor', 'extends ProxyCommand', text)
    text = re.sub(r'extends Command\b', 'extends ProxyCommand', text)
    # imports
    pkg_end = text.index(';', text.index('package ')) + 1
    body = text[pkg_end:]
    own_pkg = re.search(r'package ([\w.]+);', text).group(1)
    needed = []
    for pattern, fqn in IMPORTS.items():
        if fqn.rsplit('.', 1)[0] == own_pkg: continue
        if re.search(pattern, re.sub(r'^import [^\n]*\n', '', body, flags=re.M)) and ('import ' + fqn + ';') not in body:
            needed.append('import ' + fqn + ';')
    first_import = body.find('import ')
    if needed:
        if first_import < 0: body = '\n\n' + '\n'.join(needed) + '\n' + body.lstrip('\n')
        else: body = body[:first_import] + '\n'.join(needed) + '\n' + body[first_import:]
    return text[:pkg_end] + body

for rel in FILES:
    src = SRC / rel
    dst = DST / rel
    dst.parent.mkdir(parents=True, exist_ok=True)
    dst.write_text(port(src.read_text(), rel))
    print('ported', rel)
