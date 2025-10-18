package guiStudentBoard;

import entityClasses.Post;                         // <-- use your new immutable Post
import services.ThreadService;

import java.time.LocalDateTime;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;

/**
 * ControllerStudentBoard
 *
 * In-memory service for student discussions.
 * Uses entityClasses.Post (immutable) + an in-controller Reply class.
 * Tracks per-user read state in maps (since Post is immutable and pure domain).
 *
 * Public API used by ViewStudentBoard:
 *  - Set<String> getAllowedThreads()
 *  - Post createPost(String author, String content, String thread)
 *  - boolean deletePost(int postId)
 *  - Reply addReply(int postId, String author, String content)
 *  - List<Map<String,Object>> listPostSummaries(String username, boolean othersOnly)
 *  - List<Post> listUnreadPosts(String username)
 *  - List<Post> searchPosts(String keyword, String thread)
 *  - void markPostRead(int postId, String username)
 *  - List<Reply> listReplies(int postId, String username, boolean unreadOnly)
 *  - Map<String,Object> getPostSummary(Post post, String username)
 *  - String getReplyDisplayContent(int replyId)
 *  - List<String> listThreads()
 */
public class controllerStudentBoard {

    private static final String DEFAULT_THREAD = "General";

    private final ThreadService threads;

    public controllerStudentBoard(ThreadService threads) {
        this.threads = threads;
    }

    // ------------------ Model classes ------------------

    public static class Reply {
        private final int id;
        private final String author;
        private final String content;
        private final LocalDateTime createdAt;
        private final int parentPostId;

        // Per-reply readers
        private final Set<String> readers = new HashSet<>();

        public Reply(int id, String author, String content, int parentPostId) {
            this.id = id;
            this.author = author;
            this.content = content;
            this.parentPostId = parentPostId;
            this.createdAt = LocalDateTime.now();
        }
        
//      public Post(int id, String author, String content, String thread) {
//      this.id = id;
//      this.author = author;
//      this.content = content;
//      String t = (thread == null || thread.isBlank()) ? "General" : thread.trim();
//      this.thread = ALLOWED_THREADS.contains(t) ? t : "General";
//      this.createdAt = LocalDateTime.now();
//  }
  
//  public Post(int id, String author, String content, String thread, ThreadService ts) {
//      this.id = id;
//      this.author = author;
//      this.content = content;
//      String t = (thread == null || thread.isBlank()) ? "General" : thread.trim();
//      this.thread = ts.hasThread(t) ? t : "General";
//      this.createdAt = LocalDateTime.now();
//  }

        public void markRead(String username) { readers.add(username); }
        public boolean isReadBy(String username) { return readers.contains(username); }

        public int getId() { return id; }
        public String getAuthor() { return author; }
        public String getContent() { return content; }
        public LocalDateTime getCreatedAt() { return createdAt; }
        public int getParentPostId() { return parentPostId; }
    }

    // ------------------ Store ------------------
    private final Map<Integer, Post> posts = new LinkedHashMap<>();
    private final Map<Integer, Reply> replies = new LinkedHashMap<>();
    private final AtomicInteger postIdCounter = new AtomicInteger(1);
    private final AtomicInteger replyIdCounter = new AtomicInteger(1);

    // Read tracking (postId -> set of usernames)
    private final Map<Integer, Set<String>> postReaders = new HashMap<>();

    // ------------------ API methods ------------------

    /** Threads allowed for posting (from ThreadService). */
    public Set<String> getAllowedThreads() {
        return new LinkedHashSet<>(threads.listThreads()); // keeps order stable in UI
    }

    /** Also handy for other UIs. */
    public List<String> listThreads() { return threads.listThreads(); }

    /** Create a new post (defaults to "General" if thread invalid). */
    public Post createPost(String author, String content, String thread) {
        int id = postIdCounter.getAndIncrement();
        String t = (thread == null || thread.isBlank()) ? DEFAULT_THREAD : thread.trim();
        if (!threads.hasThread(t)) t = DEFAULT_THREAD;

        // Use immutable entity + validation inside Post.createNew
        Post post = Post.createNew(id, author, t, content);
        posts.put(id, post);
        return post;
    }

    /**
     * Delete a post by id (soft delete). Replies are preserved; viewers see "[deleted]".
     * Returns true if the post existed (now soft-deleted).
     */
    public boolean deletePost(int postId) {
        Post existing = posts.get(postId);
        if (existing == null) return false;
        posts.put(postId, existing.softDeleted());   // <-- immutable replacement
        return true;
    }

    /** Add a reply to a post. Returns the new reply or null if post not found. */
    public Reply addReply(int postId, String author, String content) {
        if (!posts.containsKey(postId)) return null;
        int id = replyIdCounter.getAndIncrement();
        Reply reply = new Reply(id, author, content, postId);
        replies.put(id, reply);
        return reply;
    }

    /** List all posts (newest first). */
    public List<Post> listAllPosts() {
        return posts.values().stream()
                .sorted(Comparator.comparing(Post::getCreatedAt).reversed())
                .collect(Collectors.toList());
    }

    /** Search posts by keyword (case-insensitive) and optional thread. */
    public List<Post> searchPosts(String keyword, String thread) {
        String k = (keyword == null) ? "" : keyword.toLowerCase();
        return posts.values().stream()
                .filter(p -> thread == null || thread.isBlank() || p.getThread().equalsIgnoreCase(thread))
                .filter(p -> p.getRawContent().toLowerCase().contains(k))
                .sorted(Comparator.comparing(Post::getCreatedAt).reversed())
                .collect(Collectors.toList());
    }

    /** Mark a post as read by username. */
    public void markPostRead(int postId, String username) {
        postReaders.computeIfAbsent(postId, __ -> new HashSet<>()).add(username);
    }

    private boolean isPostReadBy(int postId, String username) {
        return postReaders.getOrDefault(postId, Collections.emptySet()).contains(username);
    }

    /** Mark a reply as read by username. */
    public void markReplyRead(int replyId, String username) {
        Reply reply = replies.get(replyId);
        if (reply != null) reply.markRead(username);
    }

    /** Posts the user has NOT read (newest first). */
    public List<Post> listUnreadPosts(String username) {
        return posts.values().stream()
                .filter(p -> !isPostReadBy(p.getId(), username))
                .sorted(Comparator.comparing(Post::getCreatedAt).reversed())
                .collect(Collectors.toList());
    }

    /** List replies on a post; unreadOnly filters using the username. */
    public List<Reply> listReplies(int postId, String username, boolean unreadOnly) {
        // Replies are not stored on Post anymore; we filter by parentPostId
        return replies.values().stream()
                .filter(r -> r.getParentPostId() == postId)
                .filter(r -> !unreadOnly || !r.isReadBy(username))
                .sorted(Comparator.comparing(Reply::getCreatedAt))
                .collect(Collectors.toList());
    }

    /** Compose a summary map for a post suitable for a TableView row. */
    public Map<String, Object> getPostSummary(Post post, String username) {
        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("id", post.getId());
        summary.put("author", post.getAuthor());
        summary.put("thread", post.getThread());
        summary.put("content", post.getContent());               // masked if deleted
        summary.put("createdAt", post.getCreatedAt());
        summary.put("deleted", post.isDeleted());
        long replyCount = replies.values().stream()
                .filter(r -> r.getParentPostId() == post.getId()).count();
        summary.put("replies", replyCount);
        long unreadReplies = replies.values().stream()
                .filter(r -> r.getParentPostId() == post.getId())
                .filter(r -> !r.isReadBy(username)).count();
        summary.put("unreadReplies", unreadReplies);
        summary.put("read", isPostReadBy(post.getId(), username));
        return summary;
    }

    /** Convenience: list summaries for feed UI. */
    public List<Map<String, Object>> listPostSummaries(String username, boolean othersOnly) {
        return (othersOnly
                ? listAllPosts().stream().filter(p -> !p.getAuthor().equals(username))
                : listAllPosts().stream())
                .map(p -> getPostSummary(p, username))
                .collect(Collectors.toList());
    }

    /** When viewing a reply, append a note if the parent post was deleted. */
    public String getReplyDisplayContent(int replyId) {
        Reply r = replies.get(replyId);
        if (r == null) return "";
        Post parent = posts.get(r.getParentPostId());
        String suffix = (parent != null && parent.isDeleted())
                ? "  (original post has been deleted)" : "";
        return r.getContent() + suffix;
    }
}
