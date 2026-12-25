// SPDX-License-Identifier: GPL-3.0-or-later
#pragma once
// iOS 12.5.8 (16H88, iPhone7,1, n56ap) compatibility skeleton.
//
// PURPOSE: porting aid for routing BSD syscalls / Mach traps in iDroid's ikernel.
// DO NOT treat numbers here as authoritative. Fill/verify against XNU 4903.x:
//   - bsd/kern/syscalls.master  (BSD syscalls)
//   - osfmk/kern/syscall_sw.c   (Mach traps)
//   - libsyscall/               (user-visible wrappers)
//
// Target: Darwin 18.7.0 / XNU 4903.x, arm64 (A8, no arm64e/PAC).

#include <cstdint>
#include <cstddef>

namespace ios12 {

enum class Action : uint8_t {
    Unimplemented = 0, // log + return ENOSYS
    Passthrough,       // forward/translate directly
    Emulate,           // ikernel-side emulation
    StubErrno,         // return fixed errno
};

struct BsdRoute {
    uint16_t nr;           // BSD syscall number (arm64 XNU table)
    const char* name;
    Action action;
    int stub_errno;        // used when action == StubErrno
    const char* xnu_ref;   // source of truth to verify against
    const char* note;
};

struct MachTrapRoute {
    int32_t trap;          // Mach trap number
    const char* name;
    Action action;
    const char* xnu_ref;
    const char* note;
};

// --- BSD syscalls (SKELETON: verify numbers with XNU 4903.x) ---
// clang-format off
inline constexpr BsdRoute kBsd[] = {
    {  1, "exit",             Action::Emulate,   0,  "bsd/kern/kern_exit.c",      "process exit / task teardown" },
    {  2, "fork",             Action::StubErrno, 78, "bsd/kern/kern_fork.c",      "ENOSYS; iOS userspace mostly uses posix_spawn" },
    {  3, "read",             Action::Passthrough,0,  "bsd/kern/sys_generic.c",    "fd read" },
    {  4, "write",            Action::Passthrough,0,  "bsd/kern/sys_generic.c",    "fd write" },
    {  5, "open",             Action::Emulate,   0,  "bsd/vfs/vfs_syscalls.c",    "path translation into sandbox/rootfs" },
    {  6, "close",            Action::Passthrough,0,  "bsd/kern/sys_generic.c",    "" },
    { 20, "getpid",           Action::Emulate,   0,  "bsd/kern/kern_prot.c",      "virtual pid" },
    { 33, "access",           Action::Emulate,   0,  "bsd/vfs/vfs_syscalls.c",    "path translation" },
    { 59, "execve",           Action::Emulate,   0,  "bsd/kern/kern_exec.c",      "exec new image" },
    { 73, "munmap",           Action::Emulate,   0,  "bsd/vm/vm_mmap.c",          "" },
    { 74, "mprotect",         Action::Emulate,   0,  "bsd/vm/vm_mmap.c",          "" },
    {197, "mmap",             Action::Emulate,   0,  "bsd/vm/vm_mmap.c",          "" },
    {199, "lseek",            Action::Passthrough,0,  "bsd/vfs/vfs_syscalls.c",    "" },
    // TODO: generate full table from XNU 4903.x syscalls.master
};
// clang-format on

// --- Mach traps (SKELETON: verify numbers with XNU 4903.x) ---
// clang-format off
inline constexpr MachTrapRoute kMachTraps[] = {
    { -10, "_kernelrpc_mach_vm_allocate_trap",      Action::Emulate, "osfmk/kern/syscall_sw.c", "VERIFY number" },
    { -12, "_kernelrpc_mach_vm_deallocate_trap",    Action::Emulate, "osfmk/kern/syscall_sw.c", "VERIFY number" },
    { -15, "_kernelrpc_mach_vm_map_trap",           Action::Emulate, "osfmk/kern/syscall_sw.c", "VERIFY number" },
    { -26, "mach_reply_port",                       Action::Emulate, "osfmk/kern/syscall_sw.c", "VERIFY number" },
    { -27, "thread_self_trap",                      Action::Emulate, "osfmk/kern/syscall_sw.c", "VERIFY number" },
    { -28, "task_self_trap",                        Action::Emulate, "osfmk/kern/syscall_sw.c", "VERIFY number" },
    { -29, "host_self_trap",                        Action::Emulate, "osfmk/kern/syscall_sw.c", "VERIFY number" },
    { -31, "mach_msg_trap",                         Action::Emulate, "osfmk/ipc/mach_msg.c",    "CRITICAL; VERIFY number" },
    // TODO: generate full table from XNU 4903.x syscall_sw.c
};
// clang-format on

struct UnknownSyscallLog {
    uint32_t nr;
    uint64_t count;
    uint64_t first_pid;
    uint64_t first_pc;
    const char* name; // optional
};

} // namespace ios12
